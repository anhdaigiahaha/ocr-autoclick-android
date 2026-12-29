package com.ocrautoclick.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.materialswitch.MaterialSwitch
import com.ocrautoclick.OcrAutoClickApp
import com.ocrautoclick.R
import com.ocrautoclick.databinding.ActivityScriptEditorBinding
import com.ocrautoclick.model.MacroScript
import com.ocrautoclick.model.MacroStep
import java.util.Collections

class ScriptEditorActivity : AppCompatActivity() {

    private lateinit var binding: ActivityScriptEditorBinding
    private lateinit var script: MacroScript
    private val steps = mutableListOf<MacroStep>()
    private lateinit var adapter: StepsAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityScriptEditorBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val repo = OcrAutoClickApp.instance.repository
        val scriptId = intent.getStringExtra(EXTRA_SCRIPT_ID)
        script = repo.getById(scriptId) ?: run {
            Toast.makeText(this, "Không tìm thấy kịch bản", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        steps.clear()
        steps.addAll(script.steps)

        binding.etScriptName.setText(script.name)
        binding.etLoopCount.setText(script.loopCount.toString())
        binding.etLoopDelay.setText(script.loopDelayMs.toString())

        adapter = StepsAdapter(
            items = steps,
            onEdit = { idx, step ->
                StepEditorDialog.show(this, step) { updated ->
                    steps[idx] = updated
                    adapter.notifyItemChanged(idx)
                    updateHeader()
                }
            },
            onToggle = { idx, enabled ->
                steps[idx] = steps[idx].copy(enabled = enabled)
                adapter.notifyItemChanged(idx)
            },
            onDelete = { idx ->
                steps.removeAt(idx)
                adapter.notifyDataSetChanged()
                updateHeader()
            }
        )

        binding.rvSteps.layoutManager = LinearLayoutManager(this)
        binding.rvSteps.adapter = adapter

        val touchHelper = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(
            ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0
        ) {
            override fun onMove(
                rv: RecyclerView,
                vh: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder
            ): Boolean {
                val from = vh.bindingAdapterPosition
                val to = target.bindingAdapterPosition
                Collections.swap(steps, from, to)
                adapter.notifyItemMoved(from, to)
                return true
            }

            override fun onSwiped(vh: RecyclerView.ViewHolder, direction: Int) {}

            override fun clearView(rv: RecyclerView, vh: RecyclerView.ViewHolder) {
                super.clearView(rv, vh)
                adapter.notifyDataSetChanged()
            }
        })
        touchHelper.attachToRecyclerView(binding.rvSteps)

        binding.btnAddStep.setOnClickListener {
            StepEditorDialog.show(this, null) { newStep ->
                steps.add(newStep)
                adapter.notifyItemInserted(steps.lastIndex)
                updateHeader()
            }
        }

        binding.btnEditorBack.setOnClickListener { finish() }
        binding.btnEditorSave.setOnClickListener { saveAndClose() }

        updateHeader()
    }

    private fun updateHeader() {
        binding.tvStepsHeader.text = "Các bước (${steps.size}) • Giữ và kéo để đổi thứ tự"
    }

    private fun saveAndClose() {
        val name = binding.etScriptName.text.toString().trim().ifBlank { "Kịch bản mới" }
        val loops = (binding.etLoopCount.text.toString().toIntOrNull() ?: 1).coerceAtLeast(0)
        val loopDelay = (binding.etLoopDelay.text.toString().toLongOrNull() ?: 500L).coerceAtLeast(0L)
        val updated = script.copy(
            name = name,
            loopCount = loops,
            loopDelayMs = loopDelay,
            steps = steps.toList()
        )
        OcrAutoClickApp.instance.repository.save(updated)
        Toast.makeText(this, "Đã lưu \"$name\"", Toast.LENGTH_SHORT).show()
        finish()
    }

    private class StepsAdapter(
        private val items: MutableList<MacroStep>,
        private val onEdit: (Int, MacroStep) -> Unit,
        private val onToggle: (Int, Boolean) -> Unit,
        private val onDelete: (Int) -> Unit
    ) : RecyclerView.Adapter<StepsAdapter.VH>() {

        class VH(view: View) : RecyclerView.ViewHolder(view) {
            val tvIdx: TextView = view.findViewById(R.id.tv_step_index)
            val tvTitle: TextView = view.findViewById(R.id.tv_step_title)
            val tvSubtitle: TextView = view.findViewById(R.id.tv_step_subtitle)
            val swEnabled: MaterialSwitch = view.findViewById(R.id.sw_step_enabled)
            val btnDelete: ImageButton = view.findViewById(R.id.btn_step_delete)
            val infoArea: View = view.findViewById(R.id.layout_step_info)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_step, parent, false)
            return VH(v)
        }

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val step = items[position]
            holder.tvIdx.text = (position + 1).toString()
            holder.tvTitle.text = step.displayTitle()
            holder.tvSubtitle.text = step.summarySubtitle()
            holder.itemView.alpha = if (step.enabled) 1f else 0.55f

            holder.swEnabled.setOnCheckedChangeListener(null)
            holder.swEnabled.isChecked = step.enabled
            holder.swEnabled.setOnCheckedChangeListener { _, isChecked ->
                val pos = holder.bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) onToggle(pos, isChecked)
            }
            holder.infoArea.setOnClickListener {
                val pos = holder.bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) onEdit(pos, items[pos])
            }
            holder.btnDelete.setOnClickListener {
                val pos = holder.bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) onDelete(pos)
            }
        }
    }

    companion object {
        private const val EXTRA_SCRIPT_ID = "script_id"

        fun open(context: Context, scriptId: String) {
            context.startActivity(
                Intent(context, ScriptEditorActivity::class.java).apply {
                    putExtra(EXTRA_SCRIPT_ID, scriptId)
                }
            )
        }
    }
}
