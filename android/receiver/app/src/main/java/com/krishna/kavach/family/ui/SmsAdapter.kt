package com.krishna.kavach.family.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.krishna.kavach.family.R
import com.krishna.kavach.family.data.SmsFormat
import com.krishna.kavach.family.data.SmsItem
import com.krishna.kavach.family.databinding.ItemSmsBinding

class SmsAdapter : ListAdapter<SmsItem, SmsAdapter.Holder>(Diff) {

    class Holder(val binding: ItemSmsBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(ItemSmsBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val sms = getItem(position)
        val b = holder.binding
        val ctx = b.root.context
        b.direction.text = SmsFormat.direction(sms.type)
        b.direction.setTextColor(
            ContextCompat.getColor(ctx, if (sms.type == "out") R.color.kavach_green else R.color.kavach_blue)
        )
        b.address.text = SmsFormat.counterpart(sms.address)
        b.time.text = SmsFormat.time(sms.ts)
        b.body.text = sms.body
    }

    private object Diff : DiffUtil.ItemCallback<SmsItem>() {
        override fun areItemsTheSame(a: SmsItem, b: SmsItem) = a.id == b.id
        override fun areContentsTheSame(a: SmsItem, b: SmsItem) = a == b
    }
}
