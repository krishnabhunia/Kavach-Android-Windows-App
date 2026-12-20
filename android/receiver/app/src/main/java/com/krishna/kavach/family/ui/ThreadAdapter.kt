package com.krishna.kavach.family.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.krishna.kavach.family.data.SmsFormat
import com.krishna.kavach.family.data.SmsThread
import com.krishna.kavach.family.data.SmsThreads
import com.krishna.kavach.family.databinding.ItemThreadBinding

/** Conversation list: one row per contact with the last message preview. */
class ThreadAdapter(private val onOpen: (SmsThread) -> Unit) :
    ListAdapter<SmsThread, ThreadAdapter.Holder>(Diff) {

    class Holder(val binding: ItemThreadBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(ItemThreadBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val t = getItem(position)
        val b = holder.binding
        b.address.text = t.address
        b.count.text = t.count.toString()
        b.time.text = SmsFormat.time(t.last.ts)
        b.snippet.text = SmsThreads.snippet(t.last)
        b.root.setOnClickListener { onOpen(t) }
    }

    private object Diff : DiffUtil.ItemCallback<SmsThread>() {
        override fun areItemsTheSame(a: SmsThread, b: SmsThread) = a.key == b.key
        override fun areContentsTheSame(a: SmsThread, b: SmsThread) = a == b
    }
}
