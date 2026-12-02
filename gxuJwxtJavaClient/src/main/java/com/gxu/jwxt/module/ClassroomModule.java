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

/** 空闲教室查询模块。 */
public class ClassroomModule {
    private static final String GNMKDM = "N2155";
    private static final String REFERER = "/jwglxt/cdjy/cdjy_cxKxcdlb.html?gnmkdm=" + GNMKDM;
    private final JwxtSession session;

    public ClassroomModule(JwxtSession session) { this.session = session; }

    /** 查询指定校区所有满足条件的教室。空字符串代表不限定该条件。 */
    public PagedResult<Classroom> search(String year, Term term, String campusId,
                                          String classroomName, String buildingCode) throws IOException {
        return search(year, term, campusId, classroomName, buildingCode, "", "", new PageQuery());
    }

    /** 查询指定校区所有满足条件的教室，支持 jqGrid 分页。 */
    public PagedResult<Classroom> search(String year, Term term, String campusId,
                                          String classroomName, String buildingCode,
                                          PageQuery page) throws IOException {
        return search(year, term, campusId, classroomName, buildingCode, "", "", page);
    }

    /**
     * 查询指定校区所有满足条件的教室，可按起始/结束节次筛选（qssj/jssj），支持 jqGrid 分页。
     *
     * <p>{@code startPeriod}/{@code endPeriod} 传空字符串表示不限定节次；节次用教务展示的
     * 「节」数字表示（如 1-2 节 = startPeriod "1"、endPeriod "2"）。</p>
     *
     * <p>注意：qssj/jssj 的取值格式来自接口文档的参数表，尚未用真实账号单独验证过筛选效果；
     * 服务端若忽略这两个参数，结果会退化为「该学期全部教室 + 其它筛选条件下发」。</p>
     */
    public PagedResult<Classroom> search(String year, Term term, String campusId,
                                          String classroomName, String buildingCode,
                                          String startPeriod, String endPeriod,
                                          PageQuery page) throws IOException {
        session.ensureLogin();
        Map<String, String> data = page.toMap(new LinkedHashMap<>() {{
            put("xnm", year);
            put("xqm", term.code());
            put("xqh_id", campusId);
            put("jyfs", "1");
            put("qssj", startPeriod != null ? startPeriod : "");
            put("jssj", endPeriod != null ? endPeriod : "");
            put("cdmc", classroomName != null ? classroomName : "");
            put("lh", buildingCode != null ? buildingCode : "");
            put("cdlb_id", "");
            put("cdejlb_id", "");
            put("qszws", "");
            put("jszws", "");
            put("sjfw", "");
            put("cdjylx", "");
        }});
        String body = session.post("/jwglxt/cdjy/cdjy_cxKxcdlb.html?doType=query&gnmkdm=" + GNMKDM,
            data, REFERER);
        return JsonSupport.page(body, Classroom.class);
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
