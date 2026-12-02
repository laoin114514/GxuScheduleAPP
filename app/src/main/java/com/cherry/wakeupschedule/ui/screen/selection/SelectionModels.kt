package com.cherry.wakeupschedule.ui.screen.selection

import com.gxu.jwxt.model.CourseConfirmation
import com.gxu.jwxt.model.CourseSelectionStatus
import com.gxu.jwxt.model.CreditConfirmationSummary

/**
 * 选课核对页的 UI 模型与纯逻辑。
 *
 * 本文件刻意不依赖 Android：教务 `CourseConfirmation` → 列表 UI 模型的映射、
 * 顶部汇总卡文案、以及「已选但本地未出成绩」的课程名对比，都可以在 JVM 单测里直接验证。
 *
 * 数据全部来自 `gxuJwxtJavaClient` 的 [com.gxu.jwxt.module.SelectionModule]（只读），
 * 本页不提供选课/退课/确认等任何写操作。
 */

/** 正选（N253512）开放状态。UNKNOWN 与请求失败都映射为 null，页面上不展示状态 chip。 */
enum class SelectionOpenState { OPEN, CLOSED }

/** 整学期「选课结果确认」状态。isConfirmed 接口失败时按「未知」展示，不做猜测。 */
enum class ConfirmState { CONFIRMED, UNCONFIRMED, UNKNOWN }

/** 课程行上的小标签：必修 / 重修 / 辅修（对应 bixbj / cxbj / fxbj）。 */
enum class SelectionTagKind { COMPULSORY, RETAKE, MINOR }

data class SelectionTag(
    val kind: SelectionTagKind,
    val label: String
)

/** 顶部汇总卡的全部展示内容（颜色/可见性由页面按语义决定）。 */
data class SelectionSummaryUi(
    /** 已选课程门数（确认列表返回的条目数） */
    val courseCount: Int,
    /** 未确认学分；接口不可用时为「—」 */
    val unconfirmedCredits: String,
    /** 已确认学分；接口不可用时为「—」 */
    val confirmedCredits: String,
    /** 学分确认时间窗；null 表示接口没给或为空，整行隐藏 */
    val confirmationWindow: String?,
    val confirmState: ConfirmState,
    /** null 表示状态未知/接口失败，不展示 chip */
    val openState: SelectionOpenState?
) {
    val confirmStateLabel: String
        get() = when (confirmState) {
            ConfirmState.CONFIRMED -> "已确认选课"
            ConfirmState.UNCONFIRMED -> "未确认选课"
            ConfirmState.UNKNOWN -> "确认状态未知"
        }

    val openStateLabel: String?
        get() = when (openState) {
            SelectionOpenState.OPEN -> "正选开放中"
            SelectionOpenState.CLOSED -> "正选已结束"
            null -> null
        }
}

/** 课程列表一行所需的全部内容（已把教务原始字段归一化成适合直出的文案）。 */
data class SelectionCourseUi(
    val courseName: String,
    val teacher: String,
    /** 形如「2.5 学分」；空串表示教务没给学分，行内隐藏 */
    val credits: String,
    /** 上课时间原文 sksj；空串表示没排课 */
    val schedule: String,
    /** 上课地点原文 jxdd；空串表示地点待定 */
    val location: String,
    val confirmed: Boolean,
    val tags: List<SelectionTag>
)

/** 「未出成绩」块：最多展示 [names] 门，超出的数量由 [overflowLabel] 汇总。 */
data class MissingGradesUi(
    val names: List<String>,
    val overflowCount: Int
) {
    /** 形如「等 3 门」；没有溢出时为 null */
    val overflowLabel: String?
        get() = if (overflowCount > 0) "等 $overflowCount 门" else null
}

/** 一次查询拿到的全部只读数据；单项失败时对应字段为 null（降级，不整页失败）。 */
data class SelectionBundle(
    val confirmations: List<CourseConfirmation>,
    val creditSummary: CreditConfirmationSummary?,
    /** isConfirmed(year, term) 的结果；失败为 null */
    val confirmed: Boolean?,
    /** regularSelectionStatus() 的结果；失败为 null */
    val openStatus: CourseSelectionStatus?
)

// ── 纯函数 ────────────────────────────────────────────────

/** 「未出成绩」chips 最多展示门数，超出的显示「等 N 门」 */
const val MAX_MISSING_GRADE_CHIPS = 8

private const val EMPTY_VALUE = "—"

/**
 * 拼装顶部汇总卡。
 *
 * @param confirmed isConfirmed 接口结果（null = 请求失败，展示「确认状态未知」）
 * @param openState 正选开放状态（null = 未知，不展示 chip）
 */
fun buildSummary(
    confirmations: List<CourseConfirmation>,
    creditSummary: CreditConfirmationSummary?,
    confirmed: Boolean?,
    openState: SelectionOpenState?
): SelectionSummaryUi = SelectionSummaryUi(
    courseCount = confirmations.size,
    unconfirmedCredits = formatCredits(creditSummary?.unconfirmedCredits),
    confirmedCredits = formatCredits(creditSummary?.confirmedCredits),
    confirmationWindow = creditSummary?.confirmationWindow
        ?.trim()
        ?.takeIf { it.isNotEmpty() },
    confirmState = when (confirmed) {
        true -> ConfirmState.CONFIRMED
        false -> ConfirmState.UNCONFIRMED
        null -> ConfirmState.UNKNOWN
    },
    openState = openState
)

/** 把 regularSelectionStatus() 的返回映射为页面状态；UNKNOWN 与失败统一为 null（不展示 chip）。 */
fun selectionOpenState(status: CourseSelectionStatus?): SelectionOpenState? =
    when (status?.state) {
        CourseSelectionStatus.State.OPEN -> SelectionOpenState.OPEN
        CourseSelectionStatus.State.CLOSED -> SelectionOpenState.CLOSED
        else -> null
    }

/** 单门课 → 列表 UI 模型。 */
fun buildCourseUi(confirmation: CourseConfirmation): SelectionCourseUi = SelectionCourseUi(
    courseName = confirmation.courseName?.trim()?.takeIf { it.isNotEmpty() } ?: "未命名课程",
    teacher = formatTeacher(confirmation.teacher),
    credits = formatCreditLabel(confirmation.credits),
    schedule = confirmation.schedule?.trim().orEmpty(),
    location = confirmation.location?.trim().orEmpty(),
    confirmed = confirmation.isConfirmed,
    tags = buildSelectionTags(confirmation)
)

/** 必修/重修/辅修标签；顺序固定为 必修 → 重修 → 辅修。 */
fun buildSelectionTags(confirmation: CourseConfirmation): List<SelectionTag> {
    val tags = mutableListOf<SelectionTag>()
    if (confirmation.isCompulsory) {
        tags += SelectionTag(SelectionTagKind.COMPULSORY, "必修")
    }
    if (confirmation.isRetake) {
        tags += SelectionTag(SelectionTagKind.RETAKE, "重修")
    }
    if (confirmation.isMinor) {
        tags += SelectionTag(SelectionTagKind.MINOR, "辅修")
    }
    return tags
}

/**
 * 列表排序：未确认的排在前面（开学季先处理待确认项），同状态内按课程名升序。
 * 保持简单稳定，不做拼音排序（教务返回顺序本身已按行政班/课程号排列）。
 */
fun sortForReview(courses: List<SelectionCourseUi>): List<SelectionCourseUi> =
    courses.sortedWith(compareBy({ it.confirmed }, { it.courseName }))

/**
 * 已选但本地没有成绩记录的课程名（用于「未出成绩」chips）。
 *
 * 课程名做去空白归一化后再比较：教务选课列表与成绩列表的课程名偶有全/半角空格差异。
 * 返回展示用原始课程名（去首尾空白、去重、保持教务顺序）。
 */
fun missingGradeCourseNames(
    selectedCourseNames: List<String>,
    gradedCourseNames: Collection<String>
): List<String> {
    val graded = gradedCourseNames.mapTo(mutableSetOf()) { normalizeCourseName(it) }
    return selectedCourseNames
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinctBy { normalizeCourseName(it) }
        .filter { normalizeCourseName(it) !in graded }
}

/** 组装「未出成绩」块：最多 [maxVisible] 门，超出部分汇总成「等 N 门」。 */
fun buildMissingGradesUi(
    missingCourseNames: List<String>,
    maxVisible: Int = MAX_MISSING_GRADE_CHIPS
): MissingGradesUi {
    val visible = missingCourseNames.take(maxVisible.coerceAtLeast(0))
    return MissingGradesUi(
        names = visible,
        overflowCount = (missingCourseNames.size - visible.size).coerceAtLeast(0)
    )
}

/**
 * 学分原文 → 展示文案。
 * 教务给的是字符串（"0" / "30.5"），不在这里做数值化，避免把 "0.0" 之类格式改掉。
 */
fun formatCredits(raw: String?): String =
    raw?.trim()?.takeIf { it.isNotEmpty() } ?: EMPTY_VALUE

/** 学分 → 行内胶囊文案「2.5 学分」；没给学分时返回空串（行内隐藏）。 */
fun formatCreditLabel(raw: String?): String {
    val value = raw?.trim().orEmpty()
    return if (value.isEmpty()) "" else "$value 学分"
}

/**
 * 教师字段 jsxx 归一化。
 *
 * 教务返回形如「<教师工号>/<教师姓名>/<职称>」（见 docs/api.md §8.1），列表里只展示姓名：
 * 取第二段；只有一段（或段数异常）时原样展示，避免出现空白。
 */
fun formatTeacher(raw: String?): String {
    val text = raw?.trim().orEmpty()
    if (text.isEmpty()) return ""
    val parts = text.split("/").map { it.trim() }
    return parts.getOrNull(1)?.takeIf { it.isNotEmpty() }
        ?: parts.firstOrNull { it.isNotEmpty() }.orEmpty()
}

/** 课程名比较用的归一化：去掉所有空白（含全角空格）。 */
private fun normalizeCourseName(name: String): String =
    name.filterNot { it.isWhitespace() }
