package com.gxu.jwxt.model;

import com.google.gson.annotations.SerializedName;

/** 可查询教室（空闲教室查询结果条目）。 */
public class Classroom {
    @SerializedName("cd_id") private String id;
    @SerializedName("cdbh") private String code;
    @SerializedName("cdmc") private String name;
    @SerializedName("cdlb_id") private String typeId;
    @SerializedName("cdlbmc") private String typeName;
    @SerializedName("jxlmc") private String buildingName;
    @SerializedName("lh") private String buildingCode;
    @SerializedName("zws") private String seats;
    @SerializedName("kszws1") private String visualSeats;
    @SerializedName("jgmc") private String department;
    @SerializedName("sfkjy") private String borrowable;
    @SerializedName("xqh_id") private String campusId;
    @SerializedName("xqmc") private String campusName;
    @SerializedName("bz") private String remark;
    @SerializedName("cdjylx") private String usageTypes;

    public String getId() { return id; }
    public String getCode() { return code; }
    public String getName() { return name; }
    public String getTypeId() { return typeId; }
    public String getTypeName() { return typeName; }
    public String getBuildingName() { return buildingName; }
    public String getBuildingCode() { return buildingCode; }

    /**
     * 座位数：优先 {@code zws}（占用/规划座位），为空或 "0" 时回退 {@code kszws1}（可视化座位）。
     *
     * <p>实测同一间教室两个字段可能一个为 0、一个为 54，UI 用这个统一取有效值。</p>
     */
    public String getSeats() {
        if (seats != null && !seats.trim().isEmpty() && !"0".equals(seats.trim())) return seats.trim();
        if (visualSeats != null && !visualSeats.trim().isEmpty()) return visualSeats.trim();
        return "";
    }

    public String getVisualSeats() { return visualSeats; }
    public String getDepartment() { return department; }
    public boolean isBorrowable() { return "是".equals(borrowable) || "1".equals(borrowable); }
    public String getCampusId() { return campusId; }
    public String getCampusName() { return campusName; }
    /** 备注（如「常态化录播」），可能为空。 */
    public String getRemark() { return remark; }
    /** 场地借用类型，如 "教学类,活动类,计算机机房类"，可能为空。 */
    public String getUsageTypes() { return usageTypes; }
}
