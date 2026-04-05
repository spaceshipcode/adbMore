package com.adbmore.secure

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

/**
 * IP adresleri listesi için RecyclerView adapter
 */
class IpAddressAdapter(
    private val onDeleteClick: (String) -> Unit
) : RecyclerView.Adapter<IpAddressAdapter.IpViewHolder>() {

    private val ipList = mutableListOf<String>()

    class IpViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val ipTextView: TextView = view.findViewById(R.id.ipTextView)
        val deleteButton: ImageButton = view.findViewById(R.id.deleteButton)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): IpViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_ip_address, parent, false)
        return IpViewHolder(view)
    }

    override fun onBindViewHolder(holder: IpViewHolder, position: Int) {
        val ip = ipList[position]
        holder.ipTextView.text = ip
        holder.deleteButton.setOnClickListener {
            onDeleteClick(ip)
        }
    }

    override fun getItemCount(): Int = ipList.size

    fun updateList(newList: List<String>) {
        ipList.clear()
        ipList.addAll(newList)
        notifyDataSetChanged()
    }

    fun addIp(ip: String) {
        if (!ipList.contains(ip)) {
            ipList.add(ip)
            notifyItemInserted(ipList.size - 1)
        }
    }

    fun removeIp(ip: String) {
        val index = ipList.indexOf(ip)
        if (index != -1) {
            ipList.removeAt(index)
            notifyItemRemoved(index)
        }
    }
}
