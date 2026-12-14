package com.torayuri.todaytodo

import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.content.Intent
import android.net.Uri
import android.graphics.Paint
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.time.LocalDate

class MainActivity : Activity() {
    private lateinit var tasks: MutableList<Task>
    private var newDue: LocalDate? = null
    private var showDone = false

    private lateinit var dateView: TextView
    private lateinit var titleInput: EditText
    private lateinit var dueButton: Button
    private lateinit var todayCheck: CheckBox
    private lateinit var todayList: LinearLayout
    private lateinit var allList: LinearLayout
    private lateinit var doneList: LinearLayout
    private lateinit var todayCount: TextView
    private lateinit var allCount: TextView
    private lateinit var doneHeader: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        applyInsets(findViewById(R.id.root))

        dateView = findViewById(R.id.today_date)
        titleInput = findViewById(R.id.add_title)
        dueButton = findViewById(R.id.add_due)
        todayCheck = findViewById(R.id.add_today)
        todayList = findViewById(R.id.today_list)
        allList = findViewById(R.id.all_list)
        doneList = findViewById(R.id.done_list)
        todayCount = findViewById(R.id.today_count)
        allCount = findViewById(R.id.all_count)
        doneHeader = findViewById(R.id.done_header)

        dueButton.setOnClickListener {
            pickDate(newDue) { d -> newDue = d; updateDueButton() }
        }
        dueButton.setOnLongClickListener { newDue = null; updateDueButton(); true }
        findViewById<Button>(R.id.add_button).setOnClickListener { addTask() }
        titleInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) { addTask(); true } else false
        }
        doneHeader.setOnClickListener { showDone = !showDone; render() }

        val versionText = findViewById<TextView>(R.id.version_text)
        versionText.text = "バージョン ${UpdateChecker.currentVersionName(this)}（タップで更新を確認）"
        versionText.setOnClickListener {
            Toast.makeText(this, "更新を確認しています…", Toast.LENGTH_SHORT).show()
            UpdateChecker.check(this, force = true) { release ->
                showUpdate(release)
                if (release == null) Toast.makeText(this, "最新のバージョンです", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun showUpdate(release: UpdateChecker.Release?) {
        val banner = findViewById<View>(R.id.update_banner)
        if (release == null || isFinishing) {
            banner.visibility = View.GONE
            return
        }
        banner.visibility = View.VISIBLE
        findViewById<TextView>(R.id.update_text).text =
            "🔔 新しいバージョン ${release.tag} があります\nダウンロード後に開くと上書きインストールできます（タスクは消えません）"
        findViewById<Button>(R.id.update_button).setOnClickListener {
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(release.apkUrl))) }
                .onFailure { Toast.makeText(this, "ブラウザを開けませんでした", Toast.LENGTH_SHORT).show() }
        }
    }

    override fun onResume() {
        super.onResume()
        tasks = TaskStore.load(this)
        render()
        showUpdate(UpdateChecker.available(this))
        UpdateChecker.check(this) { showUpdate(it) }
    }

    private fun applyInsets(root: View) {
        if (Build.VERSION.SDK_INT < 30) return
        root.setOnApplyWindowInsetsListener { v, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
    }

    // ---------------------------------------------------------------- 操作
    private fun commit() {
        TaskStore.save(this, tasks)
        tasks = TaskStore.load(this)
        render()
    }

    private fun addTask() {
        val title = titleInput.text.toString().trim()
        if (title.isEmpty()) {
            Toast.makeText(this, "やることを入力してください", Toast.LENGTH_SHORT).show()
            return
        }
        tasks.add(
            Task(
                id = TaskStore.newId(),
                title = title,
                due = newDue,
                today = if (todayCheck.isChecked) LocalDate.now() else null,
            ),
        )
        titleInput.text.clear()
        newDue = null
        todayCheck.isChecked = false
        updateDueButton()
        commit()
    }

    private fun setDone(task: Task, done: Boolean) {
        task.done = done
        task.doneAt = if (done) System.currentTimeMillis() else null
        commit()
    }

    private fun toggleToday(task: Task) {
        val today = LocalDate.now()
        task.today = if (task.today == today) null else today
        commit()
    }

    private fun editTask(task: Task) {
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_edit, null)
        val input = view.findViewById<EditText>(R.id.edit_title)
        val dueBtn = view.findViewById<Button>(R.id.edit_due)
        val clearBtn = view.findViewById<Button>(R.id.edit_due_clear)
        var due = task.due
        fun refresh() {
            dueBtn.text = due?.let { "期限: ${TaskLogic.fmtDate(it)}" } ?: "期限なし（タップで設定）"
            clearBtn.visibility = if (due == null) View.GONE else View.VISIBLE
        }
        input.setText(task.title)
        refresh()
        dueBtn.setOnClickListener { pickDate(due) { d -> due = d; refresh() } }
        clearBtn.setOnClickListener { due = null; refresh() }

        AlertDialog.Builder(this)
            .setTitle("タスクを編集")
            .setView(view)
            .setPositiveButton("保存") { _, _ ->
                val title = input.text.toString().trim()
                if (title.isNotEmpty()) task.title = title
                task.due = due
                commit()
            }
            .setNegativeButton("キャンセル", null)
            .setNeutralButton("削除") { _, _ -> confirmDelete(task) }
            .show()
    }

    private fun confirmDelete(task: Task) {
        AlertDialog.Builder(this)
            .setMessage("「${task.title}」を削除しますか？")
            .setPositiveButton("削除") { _, _ -> tasks.removeAll { it.id == task.id }; commit() }
            .setNegativeButton("キャンセル", null)
            .show()
    }

    private fun pickDate(initial: LocalDate?, onPicked: (LocalDate) -> Unit) {
        val d = initial ?: LocalDate.now()
        DatePickerDialog(this, { _, y, m, day -> onPicked(LocalDate.of(y, m + 1, day)) }, d.year, d.monthValue - 1, d.dayOfMonth)
            .show()
    }

    private fun updateDueButton() {
        dueButton.text = newDue?.let { "〆${TaskLogic.fmtDate(it)}" } ?: "期限"
    }

    // ---------------------------------------------------------------- 描画
    private enum class Mode { TODAY, ALL, DONE }

    private fun render() {
        val today = LocalDate.now()
        dateView.text = TaskLogic.fmtLongDate(today)

        val todays = TaskLogic.todayTasks(tasks, today)
        val active = TaskLogic.activeTasks(tasks)
        val done = TaskLogic.doneTasks(tasks)

        fill(todayList, todays, Mode.TODAY, "下の一覧の ☆ で今日やることを選びましょう")
        fill(allList, active, Mode.ALL, "タスクはありません")
        if (showDone) fill(doneList, done, Mode.DONE, "まだありません") else doneList.removeAllViews()
        todayCount.text = "${todays.size}件"
        allCount.text = "${active.size}件"
        doneHeader.text = "${if (showDone) "▼" else "▶"} ✅ 完了済み ${done.size}件"
    }

    private fun fill(container: LinearLayout, list: List<Task>, mode: Mode, empty: String) {
        container.removeAllViews()
        if (list.isEmpty()) {
            val tv = LayoutInflater.from(this).inflate(R.layout.item_empty, container, false) as TextView
            tv.text = empty
            container.addView(tv)
            return
        }
        val today = LocalDate.now()
        for (task in list) {
            val row = LayoutInflater.from(this).inflate(R.layout.item_task, container, false)
            val check = row.findViewById<CheckBox>(R.id.task_check)
            val title = row.findViewById<TextView>(R.id.task_title)
            val due = row.findViewById<TextView>(R.id.task_due)
            val extra = row.findViewById<TextView>(R.id.task_extra)
            val action = row.findViewById<TextView>(R.id.task_action)

            title.text = task.title
            due.text = TaskLogic.dueText(task, today)
            due.setTextColor(getColor(urgencyColor(TaskLogic.urgency(task, today))))
            extra.visibility = if (mode == Mode.ALL && TaskLogic.isLeftover(task, today)) View.VISIBLE else View.GONE

            check.isChecked = task.done
            check.setOnClickListener { setDone(task, check.isChecked) }
            if (task.done) title.paintFlags = title.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG

            when (mode) {
                Mode.TODAY -> {
                    action.text = "外す"
                    action.setOnClickListener { toggleToday(task) }
                }
                Mode.ALL -> {
                    val on = task.today == today
                    action.text = if (on) "★" else "☆"
                    action.textSize = 26f
                    action.setTextColor(getColor(if (on) R.color.star_on else R.color.sub_text))
                    action.contentDescription = if (on) "今日やるから外す" else "今日やる"
                    action.setOnClickListener { toggleToday(task) }
                }
                Mode.DONE -> {
                    action.text = "🗑"
                    action.setOnClickListener { confirmDelete(task) }
                }
            }
            row.findViewById<View>(R.id.task_body).setOnClickListener { editTask(task) }
            container.addView(row)
        }
    }
}
