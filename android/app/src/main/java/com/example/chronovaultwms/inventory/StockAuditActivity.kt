package com.example.chronovaultwms.inventory

import android.os.Bundle
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.example.chronovaultwms.R
import com.example.chronovaultwms.core.auth.SessionManager
import com.example.chronovaultwms.core.network.WarehouseEventSyncManager

class StockAuditActivity : AppCompatActivity() {

    private val viewModel: InventoryViewModel by viewModels()
    private lateinit var sessionManager: SessionManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_stock_audit)

        val root = findViewById<View>(R.id.auditRoot)
        val header = findViewById<View>(R.id.auditHeader)
        val baseHeaderTop = header.paddingTop
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            header.setPadding(
                header.paddingLeft,
                baseHeaderTop + systemBars.top,
                header.paddingRight,
                header.paddingBottom
            )
            view.setPadding(systemBars.left, 0, systemBars.right, systemBars.bottom)
            insets
        }

        sessionManager = SessionManager(this)
        val actorName = sessionManager.getFullName() ?: "Võ Công Tâm"
        val role = sessionManager.getRole().orEmpty()
        if (!com.example.chronovaultwms.core.auth.WorkflowRolePolicy.canManageWarehouseInventory(role)) {
            WarehouseEventSyncManager.recordClientError(
                context = this,
                module = WarehouseEventSyncManager.MODULE_TV4,
                eventType = "TV4_AUDIT_DENIED",
                aggregateId = "BLIND_AUDIT",
                actorName = actorName,
                errorMessage = "Từ chối truy cập Kiểm kê kho mù (vai trò $role không có quyền)"
            )
            Toast.makeText(this, "Chỉ Thủ kho (@tam_manager) hoặc Chủ cửa hàng mới có quyền chủ trì kiểm kê.", Toast.LENGTH_LONG).show()
            finish()
            return
        }

        findViewById<TextView>(R.id.btnAuditBack).setOnClickListener { finish() }

        val spinnerBin = findViewById<Spinner>(R.id.spinnerAuditBin)
        val edtScanned = findViewById<EditText>(R.id.edtScannedSerials)
        val btnStartAudit = findViewById<Button>(R.id.btnStartAudit)
        val txtAuditSummary = findViewById<TextView>(R.id.txtAuditSummary)

        val bins = listOf("K1-A02", "K1-A01", "K1-A03", "VIP-02", "VIP-01", "K2-A01")
        spinnerBin.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, bins)
        edtScanned.setText(getString(R.string.code_audit_sample_serials))

        btnStartAudit.setOnClickListener {
            val targetBin = bins[spinnerBin.selectedItemPosition]
            val scannedList = edtScanned.text.toString()
                .lines()
                .map { it.trim() }
                .filter { it.isNotEmpty() }

            viewModel.performStockAudit(targetBin, scannedList, actorName, role)
        }

        viewModel.auditResult.observe(this) { result ->
            val noneLabel = getString(R.string.code_audit_none)
            fun formatLines(items: List<String>) =
                if (items.isNotEmpty()) "   • " + items.joinToString("\n   • ") else noneLabel
            txtAuditSummary.text = resources.getQuantityString(
                R.plurals.code_audit_summary,
                result.matched.size,
                result.targetBin,
                result.matched.size,
                formatLines(result.matched),
                result.surplus.size,
                formatLines(result.surplus),
                result.deficit.size,
                formatLines(result.deficit)
            )
        }
    }
}

