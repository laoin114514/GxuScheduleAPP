package com.cherry.wakeupschedule.ui.screen.classroom

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.recyclerview.widget.RecyclerView
import com.cherry.wakeupschedule.R
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors
import com.gxu.jwxt.model.Classroom

/**
 * 空闲教室列表适配器。
 *
 * 页面是「查询一次替换一页 / 加载更多追加」的简单分页模型，没有局部刷新场景，
 * 因此直接 [submit] + `notifyDataSetChanged`（任务约定不用 DiffUtil）。
 *
 * 视觉：可借用的教室点亮主色徽标 + 主色描边；不可借用保持中性描边/文字，
 * 让「能借」的条目在长列表里一眼可辨。字段全部为空时给兜底文案，避免出现空行。
 */
class ClassroomAdapter : RecyclerView.Adapter<ClassroomAdapter.ClassroomViewHolder>() {

    private val items = mutableListOf<Classroom>()

    fun submit(list: List<Classroom>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    override fun getItemCount(): Int = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ClassroomViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_classroom, parent, false)
        return ClassroomViewHolder(view)
    }

    override fun onBindViewHolder(holder: ClassroomViewHolder, position: Int) {
        holder.bind(items[position])
    }

    inner class ClassroomViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {

        private val card: MaterialCardView = itemView.findViewById(R.id.card_classroom)
        private val name: TextView = itemView.findViewById(R.id.tv_classroom_name)
        private val building: TextView = itemView.findViewById(R.id.tv_classroom_building)
        private val type: TextView = itemView.findViewById(R.id.tv_classroom_type)
        private val seats: TextView = itemView.findViewById(R.id.tv_classroom_seats)
        private val borrowableBadge: TextView = itemView.findViewById(R.id.tv_borrowable_badge)

        fun bind(room: Classroom) {
            name.text = room.name?.takeIf { it.isNotBlank() }
                ?: room.code?.takeIf { it.isNotBlank() }
                ?: "未命名教室"
            building.text = room.buildingName?.takeIf { it.isNotBlank() }
                ?: room.buildingCode?.takeIf { it.isNotBlank() }
                ?: "未知教学楼"
            type.text = room.typeName?.takeIf { it.isNotBlank() } ?: "未分类"
            val seatCount = room.seats?.trim().orEmpty()
            seats.text = if (seatCount.isBlank()) "座位未知" else "$seatCount 座"

            val primaryColor =
                MaterialColors.getColor(itemView, com.google.android.material.R.attr.colorPrimary)
            val outlineVariant =
                MaterialColors.getColor(itemView, com.google.android.material.R.attr.colorOutlineVariant)
            val onSurfaceVariant =
                MaterialColors.getColor(itemView, com.google.android.material.R.attr.colorOnSurfaceVariant)

            val borrowable = room.isBorrowable
            borrowableBadge.text = if (borrowable) "可借用" else "不可借用"
            borrowableBadge.setTextColor(if (borrowable) primaryColor else onSurfaceVariant)
            card.strokeColor = if (borrowable) {
                ColorUtils.setAlphaComponent(primaryColor, 0x4D)
            } else {
                outlineVariant
            }
        }
    }
}
