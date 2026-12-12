package com.example.chronovaultwms.inventory

import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import com.example.chronovaultwms.R
import com.example.chronovaultwms.core.auth.SessionManager

class StockAuditActivity : AppCompatActivity() {

    private val viewModel: InventoryViewModel by viewModels()
    private lateinit var sessionManager: SessionManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_stock_audit)

        sessionManager = SessionManager(this)
        val actorName = sessionManager.getFullName() ?: "Võ Công Tâm"
        val role = sessionManager.getRole() ?: "WAREHOUSE_MANAGER"

        findViewById<TextView>(R.id.btnAuditBack).setOnClickListener { finish() }

        val spinnerBin = findViewById<Spinner>(R.id.spinnerAuditBin)
        val edtScanned = findViewById<EditText>(R.id.edtScannedSerials)
        val btnStartAudit = findViewById<Button>(R.id.btnStartAudit)
        val txtAuditSummary = findViewById<TextView>(R.id.txtAuditSummary)

        val bins = listOf("K1-A02", "K1-A01", "K1-A03", "VIP-02", "VIP-01", "K2-A01")
        spinnerBin.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, bins)
        edtScanned.setText("RLX-SUB-2026-001\nRLX-SUB-2026-004\nSURPLUS-999")

        btnStartAudit.setOnClickListener {
            val targetBin = bins[spinnerBin.selectedItemPosition]
            val scannedList = edtScanned.text.toString()
                .lines()
                .map { it.trim() }
                .filter { it.isNotEmpty() }

            viewModel.performStockAudit(targetBin, scannedList, actorName, role)
        }

        viewModel.auditResult.observe(this) { result ->
            txtAuditSummary.text = """
                📊 KẾT QUẢ ĐỐI SOÁT NGĂN KỆ ${result.targetBin}
                ──────────────────────────
                ✅ Khớp sổ sách: ${result.matched.size} chiếc
                ${if (result.matched.isNotEmpty()) "   • " + result.matched.joinToString("\n   • ") else "   (Không có)"}

                ⚠️ Thừa thực tế (Surplus): ${result.surplus.size} chiếc
                ${if (result.surplus.isNotEmpty()) "   • " + result.surplus.joinToString("\n   • ") else "   (Không có)"}

                ❌ Thiếu so với sổ sách (Deficit): ${result.deficit.size} chiếc
                ${if (result.deficit.isNotEmpty()) "   • " + result.deficit.joinToString("\n   • ") else "   (Không có)"}
            """.trimIndent()
        }
    }
}

