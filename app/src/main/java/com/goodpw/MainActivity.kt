package com.goodpw

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.BufferedReader
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private val lockHandler = Handler(Looper.getMainLooper())
    private val delayedLock = Runnable { lockVault() }
    private lateinit var store: VaultStore
    private lateinit var root: LinearLayout
    private var entries = mutableListOf<Credential>()
    private var unlocked = false
    private var choosingCsv = false
    private var legacyPasswordVault = false

    override fun onStart() {
        super.onStart()
        lockHandler.removeCallbacks(delayedLock)
    }

    override fun onStop() {
        if (unlocked && !choosingCsv) {
            lockHandler.postDelayed(delayedLock, AUTO_LOCK_DELAY_MS)
        }
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE
        )
        store = VaultStore(filesDir)
        val hasVault = store.exists()
        legacyPasswordVault = hasVault && store.usesLegacyPassword()
        showGate(isSetup = !hasVault, legacyPassword = legacyPasswordVault)
    }

    override fun onDestroy() {
        if (isFinishing) {
            store.close()
            worker.shutdown()
        }
        super.onDestroy()
    }

    @Deprecated("Uses the system document picker available on all supported Android versions")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_IMPORT_CSV && requestCode != REQUEST_EXPORT_CSV) return
        choosingCsv = false
        if (resultCode != RESULT_OK || data?.data == null) return
        val uri = data.data!!
        try {
            if (requestCode == REQUEST_IMPORT_CSV) {
                val csv = contentResolver.openInputStream(uri)?.use { input ->
                    BufferedReader(InputStreamReader(input, StandardCharsets.UTF_8)).readText()
                } ?: error("CSV 파일을 읽을 수 없습니다.")
                val result = CsvImport.parse(csv, entries)
                if (commit(entries + result.entries)) {
                    Toast.makeText(
                        this,
                        "${result.entries.size}개 항목을 가져왔습니다.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            } else {
                contentResolver.openOutputStream(uri)?.use { output ->
                    output.write(CsvExport.encode(entries).toByteArray(StandardCharsets.UTF_8))
                } ?: error("CSV 파일을 저장할 수 없습니다.")
                Toast.makeText(this, "${entries.size}개 항목을 CSV로 내보냈습니다.", Toast.LENGTH_LONG).show()
            }
        } catch (error: Exception) {
            showError(error.message ?: "CSV 파일을 처리하지 못했습니다.")
        }
    }

    private fun showGate(isSetup: Boolean, legacyPassword: Boolean = false) {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(24), dp(24), dp(24))
            setBackgroundColor(PAPER)
        }
        val title = label("GoodPW", 30, FOREST, bold = true)
        title.gravity = Gravity.CENTER
        root.addView(title, matchWrap())
        val subtitle = label(
            when {
                isSetup -> "나만의 암호 금고를 시작합니다"
                legacyPassword -> "기존 마스터 암호로 잠금 해제"
                else -> "6자리 마스터 PIN으로 잠금 해제"
            },
            16,
            MUTED
        )
        subtitle.gravity = Gravity.CENTER
        root.addView(subtitle, params(top = 8, bottom = 24))

        val password = editField(
            if (isSetup) "6자리 마스터 PIN" else if (legacyPassword) "기존 마스터 암호" else "6자리 마스터 PIN",
            password = !legacyPassword,
            numericPassword = !legacyPassword
        )
        root.addView(password, matchWrap())
        val confirmation = if (isSetup) {
            editField("6자리 PIN 확인", password = true, numericPassword = true)
        } else null
        confirmation?.let { root.addView(it, params(top = 12)) }

        val submit = Button(this).apply {
            text = if (isSetup) "금고 만들기" else "잠금 해제"
            setTextColor(Color.WHITE)
            isAllCaps = false
            minHeight = dp(52)
            background = roundedBackground(FOREST, dp(16))
        }
        root.addView(submit, params(top = 20))
        val hint = label(
            if (isSetup) {
                "6자리 PIN은 긴 암호보다 추측하기 쉽습니다. 잊으면 복구할 수 없습니다."
            } else {
                "이 기기 안에 암호화하여 저장합니다."
            },
            13,
            MUTED
        )
        root.addView(hint, params(top = 14))
        setContentView(root)

        submit.setOnClickListener {
            val passwordValue = password.text.toString()
            if (isSetup) {
                if (!MasterPin.isValid(passwordValue)) {
                    showError("마스터 PIN은 숫자 6자리여야 합니다.")
                    return@setOnClickListener
                }
                if (passwordValue != confirmation?.text?.toString()) {
                    showError("마스터 PIN이 서로 다릅니다.")
                    return@setOnClickListener
                }
            } else if (legacyPassword && passwordValue.isEmpty()) {
                showError("기존 마스터 암호를 입력해 주세요.")
                return@setOnClickListener
            } else if (!legacyPassword && !MasterPin.isValid(passwordValue)) {
                showError("마스터 PIN은 숫자 6자리여야 합니다.")
                return@setOnClickListener
            }
            val secret = passwordValue.toCharArray()
            password.text.clear()
            confirmation?.text?.clear()
            submit.isEnabled = false
            submit.text = "확인 중..."
            worker.execute {
                try {
                    val loaded = if (isSetup) {
                        store.create(secret)
                        emptyList()
                    } else {
                        store.unlock(secret)
                    }
                    runOnUiThread {
                        entries = loaded.toMutableList()
                        unlocked = true
                        if (isSetup) legacyPasswordVault = false
                        showHome()
                    }
                } catch (error: Exception) {
                    runOnUiThread {
                        submit.isEnabled = true
                        submit.text = if (isSetup) "금고 만들기" else "잠금 해제"
                        showError(
                            if (error is VaultStore.WrongPasswordOrDamagedVault) {
                                "마스터 PIN/암호가 틀렸거나 금고 파일이 손상되었습니다."
                            } else {
                                error.message ?: "금고를 열지 못했습니다."
                            }
                        )
                    }
                } finally {
                    secret.fill('\u0000')
                }
            }
        }
    }

    private fun showHome() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(33), dp(20), dp(12))
            setBackgroundColor(PAPER)
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = label("내 암호", 30, FOREST, bold = true)
        header.addView(title, LinearLayout.LayoutParams(0, dp(52), 1f))
        header.addView(actionButton("PIN 변경") { showChangePinDialog() })
        header.addView(actionButton("잠금") {
            lockVault()
        })
        root.addView(header, matchWrap())

        val search = editField("키워드 검색")
        search.background = android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
        val clearSearch = iconButton("검색어 전체 삭제", R.drawable.ic_clear) {
            search.text.clear()
        }.apply {
            visibility = View.GONE
        }
        val searchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedBackground(SURFACE, dp(14), OUTLINE)
            addView(search, LinearLayout.LayoutParams(0, -2, 1f))
            addView(clearSearch, LinearLayout.LayoutParams(dp(48), dp(48)))
        }
        root.addView(searchRow, params(top = 8, bottom = 12))

        val actions = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val importActions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        importActions.addView(actionButton("＋ 직접 입력", primary = true) { showEntryDialog(null) }, weightParams())
        importActions.addView(actionButton("CSV 가져오기") { chooseCsv() }, weightParams(start = 8))
        actions.addView(importActions, matchWrap())
        actions.addView(actionButton("CSV 내보내기") { confirmCsvExport() }, params(top = 4))
        root.addView(actions, matchWrap())

        val scroll = ScrollView(this)
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(12), 0, dp(20))
        }
        scroll.addView(list)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)

        val renderEntries = {
            list.removeAllViews()
            val query = search.text.toString().trim()
            val visible = entries.filter { it.matches(query) }
            if (visible.isEmpty()) {
                val empty = if (query.isEmpty()) "저장된 암호가 없습니다." else "검색 결과가 없습니다."
                list.addView(label(empty, 15, MUTED), params(top = 22))
            } else {
                visible.forEach { entry ->
                    val exactMatch = query.isNotEmpty() && query.equals(entry.keyword, ignoreCase = true)
                    list.addView(credentialCard(entry, exactMatch), params(bottom = 10))
                }
            }
        }
        renderEntries()
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                clearSearch.visibility = if (s.isNullOrEmpty()) View.GONE else View.VISIBLE
                renderEntries()
            }
            override fun afterTextChanged(s: android.text.Editable?) = Unit
        })
    }

    private fun credentialCard(entry: Credential, revealPassword: Boolean): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(12))
            background = roundedBackground(SURFACE, dp(18), OUTLINE)
            elevation = dp(1).toFloat()
        }
        card.addView(label(entry.keyword, 18, FOREST, bold = true), matchWrap())
        card.addView(label("ID: ${entry.id}", 12, MUTED), params(top = 2))
        var revealed = revealPassword
        val password = label(if (revealed) entry.password else "••••••••", 16, DARK)
        val passwordRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        passwordRow.addView(
            password,
            LinearLayout.LayoutParams(0, -2, 1f).apply { topMargin = dp(8) }
        )
        val reveal = iconButton(
            if (revealed) "암호 숨기기" else "암호 보기",
            if (revealed) R.drawable.ic_visibility_off else R.drawable.ic_visibility
        ) { button ->
            revealed = !revealed
            password.text = if (revealed) entry.password else "••••••••"
            button.setImageResource(if (revealed) R.drawable.ic_visibility_off else R.drawable.ic_visibility)
            button.contentDescription = if (revealed) "암호 숨기기" else "암호 보기"
        }
        passwordRow.addView(reveal, LinearLayout.LayoutParams(dp(48), dp(48)))
        card.addView(passwordRow, matchWrap())

        val notesRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        notesRow.addView(
            label(entry.notes, 14, MUTED),
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        val more = iconButton("항목 메뉴", R.drawable.ic_more) { anchor ->
            PopupMenu(this, anchor).apply {
                menu.add("수정").setOnMenuItemClickListener {
                    showEntryDialog(entry)
                    true
                }
                menu.add("삭제").setOnMenuItemClickListener {
                    confirmDelete(entry)
                    true
                }
                show()
            }
        }
        notesRow.addView(more, LinearLayout.LayoutParams(dp(48), dp(48)))
        card.addView(notesRow, params(top = 4))
        return card
    }

    private fun showEntryDialog(original: Credential?) {
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
        }
        val keyword = editField("키워드").apply { setText(original?.keyword.orEmpty()) }
        val id = editField("ID").apply { setText(original?.id.orEmpty()) }
        val password = editField("암호").apply { setText(original?.password.orEmpty()) }
        val notes = editField("메모 (notes)").apply {
            minLines = 3
            gravity = Gravity.TOP
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            setText(original?.notes.orEmpty())
        }
        form.addView(keyword, params(bottom = 10))
        if (original != null) form.addView(id, params(bottom = 10))
        form.addView(password, params(bottom = 10))
        form.addView(notes, matchWrap())
        val dialog = AlertDialog.Builder(this)
            .setTitle(if (original == null) "암호 추가" else "암호 수정")
            .setView(form)
            .setNegativeButton("취소", null)
            .setPositiveButton("저장", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val key = keyword.text.toString().trim()
                val secret = password.text.toString()
                val replacement = Credential(
                    keyword = key,
                    id = if (original == null) "" else id.text.toString(),
                    password = secret,
                    notes = notes.text.toString(),
                    primaryKey = original?.primaryKey ?: CredentialIds.assign(
                        "",
                        entries.mapTo(mutableSetOf()) { it.primaryKey }
                    ).id
                )
                val updated = entries.toMutableList()
                if (original == null) updated.add(replacement)
                else updated[updated.indexOf(original)] = replacement
                if (commit(updated)) dialog.dismiss()
            }
        }
        dialog.show()
    }

    private fun confirmDelete(entry: Credential) {
        AlertDialog.Builder(this)
            .setMessage("'${entry.keyword}' 항목을 삭제할까요?")
            .setNegativeButton("취소", null)
            .setPositiveButton("삭제") { _, _ ->
                commit(entries.filterNot { it == entry })
            }
            .show()
    }

    private fun commit(updated: List<Credential>): Boolean {
        try {
            store.save(updated)
            entries = updated.toMutableList()
            if (unlocked) showHome()
            return true
        } catch (error: Exception) {
            showError(error.message ?: "변경 내용을 저장하지 못했습니다.")
            return false
        }
    }

    private fun chooseCsv() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "text/*"
        }
        choosingCsv = true
        @Suppress("DEPRECATION")
        try {
            startActivityForResult(intent, REQUEST_IMPORT_CSV)
        } catch (error: Exception) {
            choosingCsv = false
            showError(error.message ?: "CSV 파일 선택을 열지 못했습니다.")
        }
    }

    private fun showChangePinDialog() {
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
        }
        val pin = editField("새 6자리 마스터 PIN", password = true, numericPassword = true)
        val confirmation = editField("새 PIN 확인", password = true, numericPassword = true)
        form.addView(pin, params(bottom = 10))
        form.addView(confirmation, matchWrap())
        val dialog = AlertDialog.Builder(this)
            .setTitle("마스터 PIN 변경")
            .setMessage("금고를 새 PIN으로 다시 암호화합니다. 6자리 숫자는 긴 암호보다 추측하기 쉽습니다.")
            .setView(form)
            .setNegativeButton("취소", null)
            .setPositiveButton("변경", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { button ->
                val pinValue = pin.text.toString()
                if (!MasterPin.isValid(pinValue)) {
                    showError("마스터 PIN은 숫자 6자리여야 합니다.")
                    return@setOnClickListener
                }
                if (pinValue != confirmation.text.toString()) {
                    showError("새 마스터 PIN이 서로 다릅니다.")
                    return@setOnClickListener
                }
                val secret = pinValue.toCharArray()
                pin.text.clear()
                confirmation.text.clear()
                button.isEnabled = false
                worker.execute {
                    try {
                        store.changeMasterPin(secret, entries)
                        runOnUiThread {
                            legacyPasswordVault = false
                            dialog.dismiss()
                            showHome()
                            Toast.makeText(this, "마스터 PIN을 변경했습니다.", Toast.LENGTH_SHORT).show()
                        }
                    } catch (error: Exception) {
                        runOnUiThread {
                            button.isEnabled = true
                            showError(error.message ?: "마스터 PIN을 변경하지 못했습니다.")
                        }
                    } finally {
                        secret.fill('\u0000')
                    }
                }
            }
        }
        dialog.show()
    }

    private fun confirmCsvExport() {
        AlertDialog.Builder(this)
            .setTitle("평문 CSV 내보내기")
            .setMessage(
                "내보낸 CSV에는 모든 키워드, 암호, 메모가 암호화되지 않은 상태로 저장됩니다. " +
                    "계속하려면 안전한 로컬 저장 위치를 선택하세요."
            )
            .setNegativeButton("취소", null)
            .setPositiveButton("위치 선택") { _, _ -> createCsvExportDocument() }
            .show()
    }

    private fun createCsvExportDocument() {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "text/csv"
            putExtra(Intent.EXTRA_TITLE, "goodpw-export.csv")
        }
        choosingCsv = true
        @Suppress("DEPRECATION")
        try {
            startActivityForResult(intent, REQUEST_EXPORT_CSV)
        } catch (error: Exception) {
            choosingCsv = false
            showError(error.message ?: "CSV 저장 위치 선택을 열지 못했습니다.")
        }
    }

    private fun lockVault() {
        if (!unlocked) return
        lockHandler.removeCallbacks(delayedLock)
        entries.clear()
        store.close()
        unlocked = false
        showGate(isSetup = false, legacyPassword = legacyPasswordVault)
    }

    private fun editField(
        hintText: String,
        password: Boolean = false,
        numericPassword: Boolean = false
    ): EditText =
        EditText(this).apply {
            hint = hintText
            textSize = 16f
            setTextColor(DARK)
            setHintTextColor(MUTED)
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            background = roundedBackground(SURFACE, dp(14), OUTLINE)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            minHeight = dp(52)
            setSingleLine(!hintText.contains("메모"))
            inputType = if (numericPassword) {
                InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            } else if (password) {
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            } else {
                InputType.TYPE_CLASS_TEXT
            }
            if (numericPassword) {
                filters = arrayOf(android.text.InputFilter.LengthFilter(6))
                transformationMethod = AsteriskPasswordTransformationMethod()
            }
        }

    private fun actionButton(
        textValue: String,
        primary: Boolean = false,
        action: (Button) -> Unit
    ): Button =
        Button(this).apply {
            text = textValue
            textSize = 13f
            isAllCaps = false
            minHeight = dp(48)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            setTextColor(if (primary) Color.WHITE else DARK)
            background = roundedBackground(
                if (primary) FOREST else SURFACE,
                dp(14),
                if (primary) null else OUTLINE
            )
            setOnClickListener { action(this) }
        }

    private fun iconButton(
        description: String,
        icon: Int,
        action: (ImageButton) -> Unit
    ): ImageButton =
        ImageButton(this).apply {
            contentDescription = description
            setImageResource(icon)
            imageTintList = android.content.res.ColorStateList.valueOf(DARK)
            scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(OUTLINE),
                android.graphics.drawable.ColorDrawable(Color.TRANSPARENT),
                null
            )
            setOnClickListener { action(this) }
        }

    private fun roundedBackground(color: Int, radius: Int, stroke: Int? = null) =
        android.graphics.drawable.GradientDrawable().apply {
            setColor(color)
            cornerRadius = radius.toFloat()
            stroke?.let { setStroke(dp(1), it) }
        }

    private fun label(
        textValue: String,
        size: Int,
        color: Int,
        bold: Boolean = false
    ): TextView = TextView(this).apply {
        text = textValue
        textSize = size.toFloat()
        setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun showError(message: String) {
        AlertDialog.Builder(this)
            .setMessage(message)
            .setPositiveButton("확인", null)
            .show()
    }

    private fun matchWrap() = LinearLayout.LayoutParams(-1, -2)

    private fun params(top: Int = 0, bottom: Int = 0) =
        LinearLayout.LayoutParams(-1, -2).apply {
            if (top > 0) topMargin = dp(top)
            if (bottom > 0) bottomMargin = dp(bottom)
        }

    private fun weightParams(start: Int = 0) =
        LinearLayout.LayoutParams(0, -2, 1f).apply {
            if (start > 0) marginStart = dp(start)
        }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private companion object {
        const val REQUEST_IMPORT_CSV = 101
        const val REQUEST_EXPORT_CSV = 102
        const val AUTO_LOCK_DELAY_MS = 60_000L
        val PAPER = Color.rgb(246, 246, 246)
        val SURFACE = Color.WHITE
        val FOREST = Color.rgb(0, 0, 0)
        val DARK = Color.rgb(20, 20, 20)
        val MUTED = Color.rgb(110, 110, 110)
        val OUTLINE = Color.rgb(224, 224, 224)
    }
}
