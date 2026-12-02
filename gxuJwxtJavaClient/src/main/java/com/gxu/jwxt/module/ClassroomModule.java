package com.gxu.jwxt.module;

import com.gxu.jwxt.JwxtSession;
import com.gxu.jwxt.model.CampusPeriodOptions;
import com.gxu.jwxt.model.Classroom;
import com.gxu.jwxt.model.CurrentWeekInfo;
import com.gxu.jwxt.model.PageQuery;
import com.gxu.jwxt.model.PagedResult;
import com.gxu.jwxt.model.Term;
import com.gxu.jwxt.util.AndroidCompat;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 空闲教室查询模块。
 *
 * <p>两种查询方式：</p>
 * <ul>
 *   <li>{@link #searchFree} — 教务页面默认的「按周次 + 星期 + 节次」空闲查询（jyfs=0），
 *       返回指定时段真正空闲的教室；App 的「空闲教室」页面用它；</li>
 *   <li>{@link #search} — 不限时段的教室目录查询（jyfs=1，返回全校 1700+ 间教室），
 *       只适合做列表/字典，不是「空闲」语义。</li>
 * </ul>
 *
 * <p>参数语义于 2026-12-02 用真实学生账号抓包验证：页面脚本
 * {@code /jwglxt/js/comp/jwglxt/pkgl/cdjy/kxcdlb.js} 会把勾选的周次/星期/节次
 * 拼成 {@code zcd}/{@code xqj}/{@code jcd} 位掩码后提交。</p>
 */
public class ClassroomModule {
    private static final String GNMKDM = "N2155";
    private static final String REFERER = "/jwglxt/cdjy/cdjy_cxKxcdlb.html?gnmkdm=" + GNMKDM;
    private final JwxtSession session;

    public ClassroomModule(JwxtSession session) { this.session = session; }

    /**
     * 查询「指定周次 + 星期 + 节次」真正空闲的教室（教务页面「自主借用」模式，{@code jyfs=0}）。
     *
     * <p>参数语义（2026-12-02 真实账号实测）：</p>
     * <ul>
     *   <li>{@code zcd}：周次位掩码，第 n 周为 1 表示选中，即 {@code 2^(week-1)}；</li>
     *   <li>{@code xqj}：星期，逗号分隔的数字（1=周一 … 7=周日）；</li>
     *   <li>{@code jcd}：节次位掩码，第 n 节为 1 表示选中；如 1-2 节 = {@code 2^0+2^1=3}，
     *       3-4 节 = {@code 2^2+2^3=12}，整个上午 1-4 节 = {@code 15}；</li>
     *   <li>{@code lh}：楼号，空串表示全部教学楼。</li>
     * </ul>
     *
     * <p>注意：{@code jyfs=0} 模式下不能传 {@code qssj/jssj}（那是「按日期借用」模式的日期时间参数），
     * 传了会得到教务的「系统异常」HTML 页面而不是 JSON。</p>
     *
     * @param week         周次（1 起），如 13
     * @param weekdays     星期，逗号分隔，如 "3" 或 "1,3"
     * @param periodMask   节次位掩码，见上
     * @param buildingCode 楼号 lh，空串表示全部
     * @param classroomName 教室名关键字 cdmc（支持模糊匹配），空串表示不限；
     *                      用于「查某间教室这段时间是否空闲」：空闲时返回该教室，被占用时返回空
     * @param page         jqGrid 分页（单页最多 100 条）
     */
    public PagedResult<Classroom> searchFree(String year, Term term, String campusId,
                                              int week, String weekdays, int periodMask,
                                              String buildingCode, String classroomName,
                                              PageQuery page) throws IOException {
        session.ensureLogin();
        long zcd = (week >= 1 && week <= 63) ? (1L << (week - 1)) : 0L;
        Map<String, String> data = page.toMap(new LinkedHashMap<>() {{
            put("xnm", year);
            put("xqm", term.code());
            put("xqh_id", campusId);
            put("jyfs", "0");
            put("zcd", Long.toString(zcd));
            put("xqj", weekdays != null ? weekdays : "");
            put("jcd", Integer.toString(Math.max(0, periodMask)));
            put("cdmc", classroomName != null ? classroomName : "");
            put("lh", buildingCode != null ? buildingCode : "");
            put("cdlb_id", "");
            put("cdejlb_id", "");
            put("qszws", "");
            put("jszws", "");
            put("sjfw", "");
            put("cdjylx", "");
            put("qssj", "");
            put("jssj", "");
            put("qssd", "");
            put("jssd", "");
        }});
        return query(data);
    }

    /**
     * 查询「指定日期 + 起止时间」真正空闲的教室（教务「按时间段借用」的查询模式，{@code jyfs=1}）。
     *
     * <p>2026-12-02 真实账号实测：</p>
     * <ul>
     *   <li>{@code qssj}=开始日期、{@code jssj}=结束日期，格式 {@code yyyy-MM-dd}；</li>
     *   <li>{@code qssd}=开始时间、{@code jssd}=结束时间，格式 {@code HH:mm}（服务端也接受 {@code HH:mm:ss}）；</li>
     *   <li>结果与「周次/星期/节次」模式等价：如 2026-12-02 14:00-15:30 查到 1445 间，
     *       与第13周周三 5-6 节的 1445 间一致；09:50-11:45 与 3-4 节的 1394 间一致；</li>
     *   <li>``cdmc`` 可以按教室名过滤，用于「查某间教室这段时间是否空闲」：空闲时返回该教室，
     *       被占用时返回空列表。</li>
     * </ul>
     *
     * <p>注意：{@code qssj/jssj} 只能传日期，传「日期 时间」拼接串会返回教务「错误提示」HTML 页。</p>
     *
     * @param date       查询日期，格式 {@code yyyy-MM-dd}（由周次 + 星期换算，见 App 的 ClassroomFilters）
     * @param startTime  开始时间 {@code HH:mm}（或 {@code HH:mm:ss}）
     * @param endTime    结束时间 {@code HH:mm}（或 {@code HH:mm:ss}）
     * @param buildingCode 楼号 lh，空串表示全部教学楼
     * @param classroomName 教室名关键字 cdmc（支持模糊匹配），空串表示不限
     */
    public PagedResult<Classroom> searchFreeByTime(String year, Term term, String campusId,
                                                    String date, String startTime, String endTime,
                                                    String buildingCode, String classroomName,
                                                    PageQuery page) throws IOException {
        session.ensureLogin();
        Map<String, String> data = page.toMap(new LinkedHashMap<>() {{
            put("xnm", year);
            put("xqm", term.code());
            put("xqh_id", campusId);
            put("jyfs", "1");
            put("qssj", date != null ? date : "");
            put("jssj", date != null ? date : "");
            put("qssd", normalizeTime(startTime));
            put("jssd", normalizeTime(endTime));
            put("cdmc", classroomName != null ? classroomName : "");
            put("lh", buildingCode != null ? buildingCode : "");
            put("cdlb_id", "");
            put("cdejlb_id", "");
            put("qszws", "");
            put("jszws", "");
            put("sjfw", "");
            put("cdjylx", "");
        }});
        return query(data);
    }

    /** 时间补成服务端习惯的 {@code HH:mm:ss}；空串原样返回。 */
    private static String normalizeTime(String time) {
        if (time == null) return "";
        String text = time.trim();
        if (text.isEmpty()) return "";
        if (text.length() == 5) return text + ":00";
        return text;
    }

    /**
     * 教室目录查询（{@code jyfs=1} 但不带时间参数）：返回匹配的教室、用于判断教室名是否存在，
     * 不代表空闲（空闲查询请用 {@link #searchFree} / {@link #searchFreeByTime}）。
     */
    public PagedResult<Classroom> search(String year, Term term, String campusId,
                                          String classroomName, String buildingCode) throws IOException {
        return search(year, term, campusId, classroomName, buildingCode, new PageQuery());
    }

    /** 不限时段的教室目录查询（jyfs=1），支持 jqGrid 分页。 */
    public PagedResult<Classroom> search(String year, Term term, String campusId,
                                          String classroomName, String buildingCode,
                                          PageQuery page) throws IOException {
        session.ensureLogin();
        Map<String, String> data = page.toMap(new LinkedHashMap<>() {{
            put("xnm", year);
            put("xqm", term.code());
            put("xqh_id", campusId);
            put("jyfs", "1");
            put("qssj", "");
            put("jssj", "");
            put("cdmc", classroomName != null ? classroomName : "");
            put("lh", buildingCode != null ? buildingCode : "");
            put("cdlb_id", "");
            put("cdejlb_id", "");
            put("qszws", "");
            put("jszws", "");
            put("sjfw", "");
            put("cdjylx", "");
        }});
        return query(data);
    }

    /**
     * 提交查询并解析分页 JSON。
     *
     * <p>会话失效、权限异常或参数不被接受时，教务通常返回 HTTP 200 + HTML 错误页，
     * 直接交给 Gson 会抛 {@code JsonSyntaxException}（调用方拿到的是难以理解的解析异常），
     * 这里先做内容检查，转成可读的 {@link IOException}。</p>
     */
    private PagedResult<Classroom> query(Map<String, String> data) throws IOException {
        String body = session.post("/jwglxt/cdjy/cdjy_cxKxcdlb.html?doType=query&gnmkdm=" + GNMKDM,
            data, REFERER);
        String trimmed = body == null ? "" : body.trim();
        if (!trimmed.startsWith("{")) {
            throw new IOException("教务未返回空闲教室数据（可能是登录已过期或查询参数不被接受）");
        }
        return JsonSupport.page(trimmed, Classroom.class);
    }

    /** 教室查询页面的教学楼与节次筛选项。 */
    public CampusPeriodOptions periodOptions(String year, Term term, String campusId) throws IOException {
        session.ensureLogin();
        String body = session.get("/jwglxt/cdjy/cdjy_cxXqjc.html?xnm=" + year + "&xqm="
            + term.code() + "&xqh_id=" + campusId, REFERER);
        return JsonSupport.GSON.fromJson(body, CampusPeriodOptions.class);
    }

    /** 空调相关节次，学校未配置时返回空列表。 */
    public List<String> airConditioningPeriods(String year, Term term, String campusId) throws IOException {
        session.ensureLogin();
        String body = session.get("/jwglxt/cdjy/cdjy_cxKtjc.html?xnm=" + year + "&xqm="
            + term.code() + "&xqh_id=" + campusId, REFERER);
        if ("null".equals(body.trim())) return AndroidCompat.listOf();
        return JsonSupport.GSON.fromJson(body,
            com.google.gson.reflect.TypeToken.getParameterized(List.class, String.class).getType());
    }

    /** 当前教学周、星期及整学期可选周。 */
    public CurrentWeekInfo currentWeek(String year, Term term, String campusId) throws IOException {
        session.ensureLogin();
        String body = session.post("/jwglxt/cdjy/cdjy_cxQtlb.html?gnmkdm=" + GNMKDM,
            AndroidCompat.mapOf("xnm", year, "xqm", term.code(), "xqh_id", campusId, "flag", "0"), REFERER);
        return JsonSupport.GSON.fromJson(body, CurrentWeekInfo.class);
    }

    /** 指定周、星期对应的实际日期。 */
    public List<String> dates(String year, Term term, String weekdays, String week) throws IOException {
        session.ensureLogin();
        String body = session.post("/jwglxt/cdjy/cdjy_cxDateInforma.html?gnmkdm=" + GNMKDM,
            AndroidCompat.mapOf("xnm", year, "xqm", term.code(), "xqj", weekdays, "zcd", week), REFERER);
        return JsonSupport.GSON.fromJson(body,
            com.google.gson.reflect.TypeToken.getParameterized(List.class, String.class).getType());
    }
}
