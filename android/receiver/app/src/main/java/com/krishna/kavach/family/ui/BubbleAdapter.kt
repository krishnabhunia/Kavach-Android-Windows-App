package com.krishna.kavach.family.ui

import android.view.Gravity
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.krishna.kavach.family.R
import com.krishna.kavach.family.data.SmsFormat
import com.krishna.kavach.family.data.SmsItem
import com.krishna.kavach.family.databinding.ItemBubbleBinding
import com.krishna.kavach.family.databinding.ItemDaySepBinding

/** A row in an open conversation: a day separator or one SMS bubble. */
sealed class ConvoRow {
    data class Day(val label: String) : ConvoRow()
    data class Msg(val sms: SmsItem) : ConvoRow()

    companion object {
        /** Messages oldest first -> rows with a day separator wherever the day changes. */
        fun build(messages: List<SmsItem>): List<ConvoRow> {
            val rows = ArrayList<ConvoRow>(messages.size + 4)
            var lastDay: String? = null
            for (m in messages) {
                val day = SmsFormat.day(m.ts)
                if (day != lastDay) { rows += Day(day); lastDay = day }
                rows += Msg(m)
            }
            return rows
        }
    }
}

/** Chat bubbles: received on the left, sent by the child on the right. */
class BubbleAdapter : ListAdapter<ConvoRow, RecyclerView.ViewHolder>(Diff) {

    private class DayHolder(val binding: ItemDaySepBinding) : RecyclerView.ViewHolder(binding.root)
    private class MsgHolder(val binding: ItemBubbleBinding) : RecyclerView.ViewHolder(binding.root)

    override fun getItemViewType(position: Int) = if (getItem(position) is ConvoRow.Day) DAY else MSG

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == DAY) DayHolder(ItemDaySepBinding.inflate(inflater, parent, false))
        else MsgHolder(ItemBubbleBinding.inflate(inflater, parent, false))
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = getItem(position)) {
            is ConvoRow.Day -> (holder as DayHolder).binding.label.text = row.label
            is ConvoRow.Msg -> {
                val b = (holder as MsgHolder).binding
                val out = row.sms.type == "out"
                b.body.text = row.sms.body
                b.time.text = (if (out) "Sent · " else "Received · ") + SmsFormat.time(row.sms.ts)
                b.bubble.setBackgroundResource(if (out) R.drawable.bubble_out else R.drawable.bubble_in)
                val lp = b.bubble.layoutParams as FrameLayout.LayoutParams
                lp.gravity = if (out) Gravity.END else Gravity.START
                b.bubble.layoutParams = lp
                b.time.gravity = if (out) Gravity.END else Gravity.START
            }
        }
    }

    private object Diff : DiffUtil.ItemCallback<ConvoRow>() {
        override fun areItemsTheSame(a: ConvoRow, b: ConvoRow) = when {
            a is ConvoRow.Msg && b is ConvoRow.Msg -> a.sms.id == b.sms.id
            a is ConvoRow.Day && b is ConvoRow.Day -> a.label == b.label
            else -> false
        }
        override fun areContentsTheSame(a: ConvoRow, b: ConvoRow) = a == b
    }

    private companion object {
        const val DAY = 0
        const val MSG = 1
    }
}
