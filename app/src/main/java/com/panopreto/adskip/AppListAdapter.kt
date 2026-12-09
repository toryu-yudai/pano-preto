package com.panopreto.adskip

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.panopreto.adskip.databinding.ItemAppBinding

class AppListAdapter(
    private val onToggle: (String, Boolean) -> Unit,
    private val onTeach: (String, String) -> Unit
) : RecyclerView.Adapter<AppListAdapter.ViewHolder>() {

    private var apps: List<AppEntry> = emptyList()
    private var monitored: Set<String> = emptySet()

    fun submit(apps: List<AppEntry>, monitored: Set<String>) {
        this.apps = apps
        this.monitored = monitored
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemAppBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(apps[position])
    }

    override fun getItemCount(): Int = apps.size

    inner class ViewHolder(private val binding: ItemAppBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(app: AppEntry) {
            binding.imgIcon.setImageDrawable(app.icon)
            binding.textName.text = app.label
            binding.textPackage.text = app.packageName
            binding.checkMonitored.setOnCheckedChangeListener(null)
            binding.checkMonitored.isChecked = monitored.contains(app.packageName)
            binding.checkMonitored.setOnCheckedChangeListener { _, checked ->
                onToggle(app.packageName, checked)
            }
            binding.btnTeach.setOnClickListener {
                onTeach(app.packageName, app.label)
            }
        }
    }
}
