package com.cherry.wakeupschedule.service

import android.content.Context
import android.util.LruCache
import androidx.room.withTransaction
import com.cherry.wakeupschedule.model.AppDatabase
import com.cherry.wakeupschedule.model.GradeDetailEntity
import com.cherry.wakeupschedule.model.GradeEntity
import com.gxu.jwxt.model.GradeDetail
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

internal object GradeDetails {
    private val memory = LruCache<String, GradeDetailEntity>(96)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pending = mutableMapOf<String, Deferred<GradeDetailEntity>>()

    @Synchronized fun clear() {
        scope.coroutineContext.cancelChildren()
        pending.clear()
        memory.evictAll()
    }

    private fun digest(vararg fields: String): String {
        val raw = fields.joinToString("") { "${it.length}:$it" }
        return MessageDigest.getInstance("SHA-256").digest(raw.toByteArray())
            .joinToString("") { "%02x".format(java.util.Locale.ROOT, it) }
    }

    // 与成绩变更检测共用同一套稳定身份：不含每次同步都会变的 studentId（xh_id），
    // 否则重新同步后旧分项缓存全部失联。
    fun key(account: String, g: GradeEntity) =
        digest(account, *GradeChanges.identity(g).toTypedArray())

    fun fingerprint(g: GradeEntity) = digest("1", g.score, g.percentageScore, g.gradePoint,
        g.creditGradePoint, g.credits, g.scoreVoided, g.publishedAt)

    fun encode(d: GradeDetail): String = JSONObject().apply {
        put("total", d.totalScore)
        put("usual", d.usualScore)
        put("final", d.finalScore)
        put("usualRatio", d.usualRatio)
        put("finalRatio", d.finalRatio)
        put("line", d.passLine)
        put("rows", JSONArray().apply {
            d.rows.forEach { put(JSONArray().put(it.label).put(it.value)) }
        })
    }.toString()

    fun decode(payload: String): GradeDetail {
        val json = JSONObject(payload)
        fun value(k: String) = json.optString(k).takeIf { it.isNotBlank() }
        return GradeDetail().apply {
            totalScore = value("total")
            usualScore = value("usual")
            finalScore = value("final")
            usualRatio = value("usualRatio")
            finalRatio = value("finalRatio")
            passLine = value("line")
            val data = json.getJSONArray("rows")
            for (i in 0 until data.length()) {
                val row = data.getJSONArray(i)
                addRow(row.getString(0), row.getString(1))
            }
        }
    }

    // 已结束学期也可能补录分项，按上次成功同步的时间计算有效期。
    fun fresh(entry: GradeDetailEntity, now: Long): Boolean =
        now - entry.fetchedAt in 0 until 24 * 60 * 60 * 1000L

    /** 批量分享只读本地缓存，沿用单科详情的账号、唯一性和成绩版本校验。 */
    suspend fun cachedForShare(context: Context, account: String, grades: List<GradeEntity>) =
        withContext(Dispatchers.IO) {
            val dao = AppDatabase.getInstance(context).gradeDao()
            val entries = dao.detailsForTerms(grades.map { it.semesterId }.distinct())
            matchCached(account, grades, entries)
        }

    internal fun matchCached(
        account: String, grades: List<GradeEntity>, entries: List<GradeDetailEntity>
    ): Map<GradeEntity, GradeDetail> {
        if (account.isBlank() || entries.isEmpty()) return emptyMap()
        val records = entries.associateBy { it.recordKey }
        val counts = grades.groupingBy { Triple(it.semesterId, it.classId, it.studentId) }.eachCount()
        return buildMap {
            for (grade in grades) {
                if (grade.classId.isBlank() || grade.studentId.isBlank() ||
                    counts[Triple(grade.semesterId, grade.classId, grade.studentId)] != 1) continue
                val entry = records[key(account, grade)] ?: continue
                if (entry.fingerprint != fingerprint(grade)) continue
                val detail = runCatching { decode(entry.payload) }.getOrNull() ?: continue
                put(grade, detail)
            }
        }
    }

    class Record(
        private val db: AppDatabase,
        private val grade: GradeEntity,
        private val currentAccount: () -> String,
        private val fetch: suspend () -> GradeDetail
    ) {
        constructor(context: Context, grade: GradeEntity) : this(
            AppDatabase.getInstance(context.applicationContext), grade, JwxtAuthManager::getBoundUsername, {
                JwxtAuthManager.doWithAuth { client ->
                    client.grades().detail(grade.classId, grade.schoolYear, grade.term, grade.studentId, grade.courseName)
                }.getOrThrow()
            }
        )

        private val account = currentAccount()
        private val key = key(account, grade)
        private val fingerprint = fingerprint(grade)
        private val requestId = key + fingerprint

        fun sameAccount() = account.isNotBlank() && account == currentAccount()

        // 教务详情接口不能区分同教学班内多次考试，歧义时不复用也不请求。
        suspend fun valid(): Boolean {
            if (!sameAccount() || grade.classId.isBlank() || grade.studentId.isBlank() ||
                grade.term.isBlank() || grade.schoolYear.isBlank()) return false
            val current = db.gradeDao().getGradesBySemesterId(grade.semesterId).singleOrNull {
                it.classId == grade.classId && it.studentId == grade.studentId
            } ?: return false
            return key(account, current) == key && fingerprint(current) == fingerprint
        }

        suspend fun outdated(): GradeDetailEntity? =
            db.gradeDao().detail(key)?.takeIf { sameAccount() && it.fingerprint != fingerprint }

        suspend fun cached(): GradeDetailEntity? {
            if (!sameAccount()) return null
            val row = memory.get(key) ?: db.gradeDao().detail(key) ?: return null
            if (row.fingerprint != fingerprint) return null
            memory.put(key, row)
            return row
        }

        suspend fun refresh(): GradeDetailEntity {
            val task = synchronized(GradeDetails) {
                pending[requestId] ?: scope.async(start = CoroutineStart.LAZY) {
                    check(valid())
                    val detail = fetch()
                    // 空白或无法解析的页面不能覆盖成功缓存。
                    check(detail.hasBreakdown() || !detail.totalScore.isNullOrBlank() || detail.rows.isNotEmpty())
                    val row = GradeDetailEntity(key, grade.semesterId, fingerprint, encode(detail), System.currentTimeMillis())
                    db.withTransaction {
                        check(valid())
                        db.gradeDao().saveDetail(row)
                    }
                    synchronized(GradeDetails) {
                        if (sameAccount() && isActive) memory.put(key, row)
                    }
                    row
                }.also { job ->
                    pending[requestId] = job
                    job.invokeOnCompletion { synchronized(GradeDetails) { pending.remove(requestId, job) } }
                    job.start()
                }
            }
            return task.await()
        }
    }
}
