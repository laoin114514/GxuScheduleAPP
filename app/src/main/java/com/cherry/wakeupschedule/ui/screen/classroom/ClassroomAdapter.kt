package com.cherry.wakeupschedule.ui.screen.classroom

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import com.cherry.wakeupschedule.R
import com.gxu.jwxt.model.Classroom

/** 空闲教室列表的一行：教学楼分组头 / 教室卡片。 */
sealed class ClassroomRow {
    data class BuildingHeader(val name: String, val count: Int) : ClassroomRow()
    data class Room(val classroom: Classroom) : ClassroomRow()
}

/**
 * 空闲教室列表适配器（按教学楼分组）。
 *
 * - 数据按「教学楼名 → 教室名」排序后分组：同一栋楼的教室排在一起，分组头显示该楼在
 *   本页结果中的间数（分页追加后重新分组，所以是「已加载」口径）；
 * - 条目不再展示「可借用 / 不可借用」：本页查的是指定周次/星期/节次下的空闲教室，
 *   结果是空闲集合本身；旧版对全校教室目录逐条显示「不可借用」是语义错误；
 * - 简单分页模型（查询替换 / 加载更多追加），没有局部刷新，直接 notifyDataSetChanged。
 */
class ClassroomAdapter(private val open: (Classroom) -> Unit) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    private val rows = mutableListOf<ClassroomRow>()

    fun submit(rooms: List<Classroom>) {
        rows.clear()
        val sorted = rooms.sortedWith(
            compareBy(
                { it.buildingName?.trim().orEmpty() },
                { it.name?.trim().orEmpty() }
            )
        )
        sorted.groupBy { it.buildingName?.trim().orEmpty().ifEmpty { "未标注教学楼" } }
            .forEach { (building, list) ->
                rows += ClassroomRow.BuildingHeader(building, list.size)
                list.forEach { rows += ClassroomRow.Room(it) }
            }
        notifyDataSetChanged()
    }

    override fun getItemCount(): Int = rows.size

    override fun getItemViewType(position: Int): Int =
        if (rows[position] is ClassroomRow.BuildingHeader) TYPE_HEADER else TYPE_ROOM

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == TYPE_HEADER) {
            HeaderViewHolder(inflater.inflate(R.layout.item_classroom_building, parent, false))
        } else {
            RoomViewHolder(inflater.inflate(R.layout.item_classroom, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        // 复用兜底：入场动画被滚动/数据替换打断时，条目可能残留半透明或位移
        holder.itemView.alpha = 1f
        holder.itemView.translationY = 0f
        holder.itemView.scaleX = 1f
        holder.itemView.scaleY = 1f
        when (val row = rows[position]) {
            is ClassroomRow.BuildingHeader -> (holder as HeaderViewHolder).bind(row)
            is ClassroomRow.Room -> {
                (holder as RoomViewHolder).bind(row.classroom)
                holder.itemView.setOnClickListener { open(row.classroom) }
            }
        }
    }

    inner class HeaderViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val name: TextView = itemView.findViewById(R.id.tv_building_name)
        private val count: TextView = itemView.findViewById(R.id.tv_building_count)

        fun bind(row: ClassroomRow.BuildingHeader) {
            name.text = row.name
            count.text = "已加载 ${row.count} 间"
        }
    }

    inner class RoomViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val name: TextView = itemView.findViewById(R.id.tv_classroom_name)
        private val type: TextView = itemView.findViewById(R.id.tv_classroom_type)
        private val meta: TextView = itemView.findViewById(R.id.tv_classroom_meta)

        fun bind(room: Classroom) {
            name.text = room.name?.trim().takeUnless { it.isNullOrEmpty() }
                ?: room.code?.trim().takeUnless { it.isNullOrEmpty() }
                ?: "未命名教室"

            val typeText = room.typeName?.trim().orEmpty()
            type.text = typeText
            type.isVisible = typeText.isNotEmpty()

            // 「54 座 · 常态化录播」：座位数优先，备注其次；都没有时隐藏整行
            val metaParts = mutableListOf<String>()
            room.seats?.trim()?.takeIf { it.isNotEmpty() }?.let { metaParts += "$it 座" }
            room.remark?.trim()?.takeIf { it.isNotEmpty() }?.let { metaParts += it }
            meta.text = metaParts.joinToString(" · ")
            meta.isVisible = metaParts.isNotEmpty()
        }
    }

    private companion object {
        const val TYPE_HEADER = 0
        const val TYPE_ROOM = 1
    }
}
