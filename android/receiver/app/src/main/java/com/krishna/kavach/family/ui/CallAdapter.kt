package com.krishna.kavach.family.ui

import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.krishna.kavach.family.data.CallItem
import com.krishna.kavach.family.data.DeviceNames
import com.krishna.kavach.family.data.FamilyText
import com.krishna.kavach.family.data.SmsFormat
import com.krishna.kavach.ui.Ui

/** Calls tab: one row per call, missed / rejected in red. */
class CallAdapter : ListAdapter<CallItem, CallAdapter.Holder>(Diff) {

    class Holder(val root: LinearLayout, val head: TextView, val sub: TextView) : RecyclerView.ViewHolder(root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val c = parent.context
        val root = Ui.column(c).apply {
            setPadding(0, Ui.dp(c, 8), 0, Ui.dp(c, 8))
            layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val head = Ui.text(c, "", 15f, Ui.INK, bold = true)
        val sub = Ui.text(c, "", 12f, Ui.MUTED)
        root.addView(head)
        root.addView(sub)
        return Holder(root, head, sub)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val call = getItem(position)
        holder.head.text = "${FamilyText.callLabel(call.type)} · ${SmsFormat.counterpart(call.number)}"
        holder.head.setTextColor(if (DeviceNames.isMissedCall(call.type)) Ui.RED else Ui.INK)
        holder.sub.text = "${SmsFormat.time(call.ts)} · ${FamilyText.duration(call.duration)}"
    }

    private object Diff : DiffUtil.ItemCallback<CallItem>() {
        override fun areItemsTheSame(a: CallItem, b: CallItem) = a.id == b.id
        override fun areContentsTheSame(a: CallItem, b: CallItem) = a == b
    }
}
