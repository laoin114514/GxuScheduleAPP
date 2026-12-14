package com.cherry.wakeupschedule.service

import android.content.Context
import android.util.Log
import com.cherry.wakeupschedule.model.GradeEntity
import com.cherry.wakeupschedule.model.SemesterEntity
import com.gxu.jwxt.model.GradeEntry
import com.gxu.jwxt.model.PageQuery
import com.gxu.jwxt.model.Term

/**
 * 「一次拉取全部学期成绩」的入库统计。
 *
 * @property totalCount 教务返回的成绩总条数
 * @property semesterCount 本次真正写入的学期数
 * @property unmatchedCount 无法匹配到本地学期的条数（小学期/历史学期等，只计数不落库）
 */
data class AllGradesImportResult(
    val totalCount: Int,
    val semesterCount: Int,
    val unmatchedCount: Int
)

/**
 * 成绩导入：从教务系统拉取指定学期的成绩并覆盖写入本地数据库。
 *
 * 与 [JwxtImportService] 的课表导入同构，区别是成绩按学期整体替换
 * （见 [GradeDataManager.saveSnapshot]），且不修改学期日期。
 */
object GradeImportService {

    private const val TAG = "GradeImportService"

    /** 单次最多取 500 条（教务单学期成绩远少于此） */
    private const val PAGE_SIZE = 500

    /** 全量成绩分页循环的安全上限：正常 2~3 页拉完，防止服务端 totalPage 异常时死循环 */
    private const val MAX_PAGES = 20

    /**
     * 拉取并保存指定学期的成绩。
     *
     * @return 成功时返回成绩条数；失败时返回异常
     */
    suspend fun fetchAndSaveGradesForSemester(
        context: Context,
        semester: SemesterEntity
    ): Result<Int> {
        // 学年/学期直接用实体字段，避免解析展示文案的字符串
        val year = semester.academicYear.substringBefore("-")
        val termCode = semester.termCode
        val term = Term.fromCode(termCode) ?: return Result.failure(IllegalStateException("无法识别学期"))

        val account = JwxtAuthManager.getBoundUsername()
        val started = System.currentTimeMillis()
        val result = JwxtAuthManager.doWithAuth { client ->
            readPages { client.grades().term(year, term, PageQuery(it, PAGE_SIZE)) }
        }

        // 与课表导入同款兜底：result.map 在 doWithAuth 的 try/catch 之外，
        // 落库异常以前会逃出调用方协程导致闪退，这里收敛为 Result.failure。
        return try {
            result.map { entries ->
                val now = System.currentTimeMillis()
                check(entries.all { matchesSemester(semester.academicYear, termCode, it.schoolYear, it.term) }) {
                    "成绩学期不匹配，已保留原数据"
                }
                val grades = entries.map { it.toEntity(semester.id, now) }
                GradeDataManager.getInstance(context)
                    .saveSnapshot(mapOf(semester.id to grades), account, started)
                grades.size
            }
        } catch (t: Throwable) {
            Log.e(TAG, "保存成绩失败（已兜底，不闪退）", t)
            Result.failure(t)
        }
    }

    /**
     * 一次拉取**全部学期**的成绩并按学期分组覆盖入库（绩点计算页「一键计算」用）。
     *
     * 与逐学期 [fetchAndSaveGradesForSemester] 相比：N 个学期 N 次网络请求 → 1 次
     * （jqGrid 分页循环，正常 2~3 页拉完）。落库只覆盖「本次真正返回了成绩的学期」，
     * 没返回成绩的学期保持本地旧数据不动；归不上本地学期的条目只计数、不写库
     * （见 [matchesSemester]，避免把成绩写进错误的学期）。
     *
     * @return 成功时返回 [AllGradesImportResult]；失败时返回异常
     */
    suspend fun fetchAndSaveAllGrades(context: Context): Result<AllGradesImportResult> {
        val semesters = SemesterManager.getAll()
        if (semesters.isEmpty()) {
            return Result.failure(IllegalStateException("没有可用学期，请先绑定教务账号"))
        }

        val account = JwxtAuthManager.getBoundUsername()
        val started = System.currentTimeMillis()
        val result = JwxtAuthManager.doWithAuth { client ->
            readPages { client.grades().all(PageQuery(it, PAGE_SIZE)) }
        }

        // 与逐学期导入同款兜底：result.map 在 doWithAuth 的 try/catch 之外，
        // 落库异常以前会逃出调用方协程导致闪退，这里收敛为 Result.failure。
        return try {
            result.map { entries ->
                val manager = GradeDataManager.getInstance(context)
                val bySemester = LinkedHashMap<Long, MutableList<GradeEntry>>()
                var unmatched = 0
                entries.forEach { entry ->
                    val semester = semesters.singleOrNull {
                        matchesSemester(it.academicYear, it.termCode, entry.schoolYear, entry.term)
                    }
                    if (semester == null) {
                        unmatched++
                    } else {
                        bySemester.getOrPut(semester.id) { mutableListOf() } += entry
                    }
                }
                val now = System.currentTimeMillis()
                manager.saveSnapshot(bySemester.mapValues { (id, list) ->
                    list.map { it.toEntity(id, now) }
                }, account, started)
                AllGradesImportResult(
                    totalCount = entries.size,
                    semesterCount = bySemester.size,
                    unmatchedCount = unmatched
                )
            }
        } catch (t: Throwable) {
            Log.e(TAG, "保存全量成绩失败（已兜底，不闪退）", t)
            Result.failure(t)
        }
    }

    internal fun readPages(fetch: (Int) -> com.gxu.jwxt.model.PagedResult<GradeEntry>): List<GradeEntry> {
        val all = mutableListOf<GradeEntry>()
        var expected: Pair<Int, Int>? = null
        for (page in 1..MAX_PAGES) {
            val result = fetch(page)
            val pages = result.totalPage
            val metadata = pages to result.totalResult
            check(pages in 0..MAX_PAGES && (expected == null || expected == metadata) &&
                (result.currentPage == 0 || result.currentPage == page) &&
                (pages > 0 || result.items.size < PAGE_SIZE) &&
                (pages <= 1 || result.items.isNotEmpty())) { "成绩分页不完整，已保留原数据" }
            expected = metadata
            all += result.items
            if (page >= pages) {
                check(result.totalResult == 0 || all.size == result.totalResult) { "成绩条数不一致，已保留原数据" }
                break
            }
        }
        return all
    }

    private fun GradeEntry.toEntity(semesterId: Long, now: Long) = GradeEntity(
        semesterId = semesterId,
        courseName = courseName.orEmpty(),
        classId = classId.orEmpty(),
        studentId = studentId.orEmpty(),
        score = score.orEmpty(),
        percentageScore = percentageScore.orEmpty(),
        gradePoint = gradePoint.orEmpty(),
        creditGradePoint = creditGradePoint.orEmpty(),
        credits = credits.orEmpty(),
        courseNature = courseNature.orEmpty(),
        courseCategory = courseCategory.orEmpty(),
        courseType = courseType.orEmpty(),
        courseMark = courseMark.orEmpty(),
        assessmentMethod = assessmentMethod.orEmpty(),
        examNature = examNature.orEmpty(),
        teacherName = teacherName.orEmpty(),
        schoolYear = schoolYear.orEmpty(),
        term = term.orEmpty(),
        scoreVoided = scoreVoided.orEmpty(),
        publishedAt = publishedAt.orEmpty(),
        updatedAt = now
    )
}
