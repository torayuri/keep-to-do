package com.torayuri.todaytodo

import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.WindowInsetsController
import android.widget.RadioButton
import android.widget.RadioGroup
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
import android.app.TimePickerDialog
import android.content.DialogInterface
import android.os.Handler
import android.os.Looper
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

class MainActivity : Activity() {
    private lateinit var tasks: MutableList<Task>
    private var newDue: LocalDate? = null
    private var newDueTime: LocalTime? = null
    private val ticker = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            render() // 「あと○分」を更新
            ticker.postDelayed(this, 30_000)
        }
    }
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

    override fun attachBaseContext(newBase: Context) {
        // ライト/ダークの指定をアプリ画面に反映
        super.attachBaseContext(ThemePrefs.themed(newBase))
    }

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
            pickDue(newDue, newDueTime) { d, t -> newDue = d; newDueTime = t; updateDueButton() }
        }
        dueButton.setOnLongClickListener { newDue = null; newDueTime = null; updateDueButton(); true }
        findViewById<Button>(R.id.add_button).setOnClickListener { addTask() }
        titleInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) { addTask(); true } else false
        }
        doneHeader.setOnClickListener { showDone = !showDone; render() }
        findViewById<View>(R.id.open_settings).setOnClickListener { showThemeDialog() }
        applyAccent()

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
        ticker.removeCallbacks(tick)
        ticker.postDelayed(tick, 30_000)
        showUpdate(UpdateChecker.available(this))
        UpdateChecker.check(this) { showUpdate(it) }
    }

    override fun onPause() {
        super.onPause()
        ticker.removeCallbacks(tick)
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
                dueTime = newDueTime,
                today = if (todayCheck.isChecked) LocalDate.now() else null,
            ),
        )
        titleInput.text.clear()
        newDue = null
        newDueTime = null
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
        var dueTime = task.dueTime
        fun refresh() {
            dueBtn.text = due?.let { "期限: ${TaskLogic.fmtDue(it, dueTime)}" } ?: "期限なし（タップで設定）"
            clearBtn.visibility = if (due == null) View.GONE else View.VISIBLE
        }
        input.setText(task.title)
        refresh()
        dueBtn.setOnClickListener { pickDue(due, dueTime) { d, t -> due = d; dueTime = t; refresh() } }
        clearBtn.setOnClickListener { due = null; dueTime = null; refresh() }

        AlertDialog.Builder(this)
            .setTitle("タスクを編集")
            .setView(view)
            .setPositiveButton("保存") { _, _ ->
                val title = input.text.toString().trim()
                if (title.isNotEmpty()) task.title = title
                task.due = due
                task.dueTime = if (due == null) null else dueTime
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

    /** 日付 → 時刻の順に選ぶ。時刻は「時刻なし」も選べる */
    private fun pickDue(initialDate: LocalDate?, initialTime: LocalTime?, onPicked: (LocalDate, LocalTime?) -> Unit) {
        val d = initialDate ?: LocalDate.now()
        DatePickerDialog(this, { _, y, m, day ->
            val date = LocalDate.of(y, m + 1, day)
            val t = initialTime ?: LocalTime.of(LocalTime.now().hour, 0)
            val timeDialog = TimePickerDialog(this, { _, h, min -> onPicked(date, LocalTime.of(h, min)) }, t.hour, t.minute, true)
            timeDialog.setTitle("時刻（分単位）")
            timeDialog.setButton(DialogInterface.BUTTON_NEGATIVE, "時刻なし") { _, _ -> onPicked(date, null) }
            timeDialog.show()
        }, d.year, d.monthValue - 1, d.dayOfMonth).show()
    }

    private fun updateDueButton() {
        dueButton.text = newDue?.let { "〆${TaskLogic.fmtDue(it, newDueTime)}" } ?: "期限"
    }

    // ---------------------------------------------------------------- テーマ
    private fun applyAccent() {
        val a = ThemePrefs.accent(this)
        findViewById<View>(R.id.root).setBackgroundColor(a.accent)
        for (id in intArrayOf(R.id.today_label, R.id.today_date, R.id.open_settings)) {
            findViewById<TextView>(id).setTextColor(a.onAccent)
        }
        @Suppress("DEPRECATION")
        window.statusBarColor = a.accent
        val lightBar = a.onAccent != Color.WHITE
        if (Build.VERSION.SDK_INT >= 30) {
            val flag = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
            window.insetsController?.setSystemBarsAppearance(if (lightBar) flag else 0, flag)
        } else {
            @Suppress("DEPRECATION")
            val decor = window.decorView
            @Suppress("DEPRECATION")
            decor.systemUiVisibility = if (lightBar) {
                decor.systemUiVisibility or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
            } else {
                decor.systemUiVisibility and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv()
            }
        }
        val tint = ColorStateList.valueOf(a.strong)
        findViewById<Button>(R.id.add_button).backgroundTintList = tint
        findViewById<Button>(R.id.update_button).backgroundTintList = tint
        dueButton.setTextColor(a.strong)
        todayCheck.buttonTintList = tint
    }

    private fun showThemeDialog() {
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_theme, null)
        val colorsBox = view.findViewById<LinearLayout>(R.id.theme_colors)
        val colorName = view.findViewById<TextView>(R.id.theme_color_name)
        val density = resources.displayMetrics.density
        val size = (40 * density).toInt()
        val margin = (5 * density).toInt()
        val ringColor = getColor(R.color.text)

        fun drawSwatches() {
            colorsBox.removeAllViews()
            val selected = ThemePrefs.accentIndex(this)
            colorName.text = ThemePrefs.ACCENTS[selected].name
            ThemePrefs.ACCENTS.chunked(5).forEachIndexed { rowIndex, row ->
                val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                row.forEachIndexed { i, accent ->
                    val index = rowIndex * 5 + i
                    val swatch = TextView(this).apply {
                        layoutParams = LinearLayout.LayoutParams(size, size).apply { setMargins(margin, margin, margin, margin) }
                        gravity = android.view.Gravity.CENTER
                        text = if (index == selected) "✓" else ""
                        setTextColor(accent.onAccent)
                        textSize = 18f
                        contentDescription = accent.name
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            setColor(accent.accent)
                            if (index == selected) setStroke((3 * density).toInt(), ringColor)
                        }
                        setOnClickListener {
                            ThemePrefs.set(this@MainActivity, accent = index)
                            applyAccent()
                            render()
                            drawSwatches()
                        }
                    }
                    line.addView(swatch)
                }
                colorsBox.addView(line)
            }
        }
        drawSwatches()

        lateinit var dialog: AlertDialog
        fun fillRadios(group: RadioGroup, labels: List<String>, checked: Int, onPick: (Int) -> Unit) {
            labels.forEachIndexed { i, label ->
                group.addView(RadioButton(this).apply {
                    id = View.generateViewId()
                    text = label
                    setTextColor(getColor(R.color.text))
                    buttonTintList = ColorStateList.valueOf(ThemePrefs.accent(this@MainActivity).strong)
                    isChecked = i == checked
                    setOnClickListener { onPick(i) }
                })
            }
        }
        fillRadios(view.findViewById(R.id.theme_mode), ThemePrefs.MODE_LABELS, ThemePrefs.mode(this)) { mode ->
            if (mode != ThemePrefs.mode(this)) {
                ThemePrefs.set(this, mode = mode)
                dialog.dismiss()
                recreate()
            }
        }
        fillRadios(
            view.findViewById(R.id.theme_widget_alpha),
            ThemePrefs.WIDGET_ALPHA_LABELS,
            ThemePrefs.widgetAlphaIndex(this),
        ) { ThemePrefs.set(this, widgetAlpha = it) }

        dialog = AlertDialog.Builder(this)
            .setTitle("テーマ")
            .setView(view)
            .setPositiveButton("閉じる", null)
            .show()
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
        val now = LocalDateTime.now()
        val today = now.toLocalDate()
        for (task in list) {
            val row = LayoutInflater.from(this).inflate(R.layout.item_task, container, false)
            val check = row.findViewById<CheckBox>(R.id.task_check)
            val title = row.findViewById<TextView>(R.id.task_title)
            val due = row.findViewById<TextView>(R.id.task_due)
            val extra = row.findViewById<TextView>(R.id.task_extra)
            val action = row.findViewById<TextView>(R.id.task_action)

            title.text = task.title
            due.text = TaskLogic.dueText(task, now)
            due.setTextColor(getColor(urgencyColor(TaskLogic.urgency(task, now))))
            extra.visibility = if (mode == Mode.ALL && TaskLogic.isLeftover(task, today)) View.VISIBLE else View.GONE

            check.buttonTintList = ColorStateList.valueOf(ThemePrefs.accent(this).strong)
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
                    action.setTextColor(if (on) ThemePrefs.accent(this).strong else getColor(R.color.sub_text))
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
