package com.gxu.jwxt.model;

import com.google.gson.annotations.SerializedName;

/**
 * 空闲教室筛选用的「节次」定义（来自 {@code cdjy_cxXqjc.html} 的 jcList）。
 *
 * <p>实测 13 条，每条对应一个「节」：</p>
 * <pre>
 * {"RSDMC":"上午","MAXJC":2,"XSDJ":1,"SJD":"08:00-08:45","JCMC":1,"RSDZJS":4}
 * </pre>
 * <ul>
 *   <li>{@code JCMC} 节号（1…13），对应查询参数 {@code jcd} 的位序；</li>
 *   <li>{@code SJD} 该节时间（"08:00-08:45"）；</li>
 *   <li>{@code RSDMC} 所属时段（上午/下午/晚上）；</li>
 *   <li>{@code MAXJC} 该时段最大节号；{@code RSDZJS} 该时段包含的节数（上午 4 / 下午 4 / 晚上 5）。</li>
 * </ul>
 */
public class CampusPeriod {
    @SerializedName("JCMC") private String name;
    @SerializedName("RSDMC") private String segmentName;
    @SerializedName("RSDZJS") private String totalPeriods;
    @SerializedName("MAXJC") private String maxPeriod;
    @SerializedName("SJD") private String timeRange;

    /** JCMC 节号（"1"…"13"）。 */
    public String getName() { return name; }

    /** 节号的数值形式；解析失败返回 0。 */
    public int getPeriodNumber() {
        if (name == null) return 0;
        try {
            return Integer.parseInt(name.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    public String getSegmentName() { return segmentName; }
    public String getTotalPeriods() { return totalPeriods; }
    public String getMaxPeriod() { return maxPeriod; }

    /** 该节的起止时间，如 "08:00-08:45"；为空表示学校没配置时间。 */
    public String getTimeRange() { return timeRange; }
}
