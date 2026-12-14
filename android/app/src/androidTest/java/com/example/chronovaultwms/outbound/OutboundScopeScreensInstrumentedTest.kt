package com.example.chronovaultwms.outbound

import android.content.Context
import android.graphics.Color
import android.os.SystemClock
import android.widget.EditText
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.*
import androidx.test.espresso.assertion.ViewAssertions.*
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.test.espresso.matcher.ViewMatchers.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.chronovaultwms.MainActivity
import com.example.chronovaultwms.R
import com.example.chronovaultwms.core.auth.SessionManager
import com.example.chronovaultwms.core.database.DatabaseSeeder
import com.example.chronovaultwms.core.database.OutboundOrderEntity
import org.hamcrest.Matchers.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Read-only UI checks; all login preferences are restored and no print service is invoked. */
@RunWith(AndroidJUnit4::class)
class OutboundScopeScreensInstrumentedTest {
    private fun withRole(role: String, action: (ActivityScenario<MainActivity>) -> Unit) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("chronovault_session", Context.MODE_PRIVATE)
        val original = prefs.all.toMap()
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    SessionManager(activity).saveSession("TV3_SCOPE_UI", "scope-ui", "Scope UI", role)
                    activity.onUserAuthenticated(role, "scope-ui")
                    activity.navigateToTab(R.id.nav_outbound)
                    activity.supportFragmentManager.executePendingTransactions()
                }
                val deadline = SystemClock.elapsedRealtime() + 10000
                var ready = false
                while (!ready && SystemClock.elapsedRealtime() < deadline) {
                    scenario.onActivity { activity ->
                        val fragment = activity.supportFragmentManager.findFragmentById(R.id.fragmentContainer) as OutboundOrderFragment
                        val model = ViewModelProvider(fragment)[OutboundViewModel::class.java]
                        ready = model.state.value != null && model.busy.value != true
                    }
                    if (!ready) SystemClock.sleep(40)
                }
                assertTrue("TV3 screen must finish its initial load", ready)
                action(scenario)
            }
        } finally {
            prefs.edit().clear().also { editor -> original.forEach { (key, value) -> when (value) {
                is String -> editor.putString(key, value)
                is Boolean -> editor.putBoolean(key, value)
                is Int -> editor.putInt(key, value)
                is Long -> editor.putLong(key, value)
                is Float -> editor.putFloat(key, value)
                is Set<*> -> editor.putStringSet(key, value.filterIsInstance<String>().toSet())
            } } }.commit()
        }
    }

    @Test fun printButtonIsOnlyShownToWarehouseRoles() {
        for (role in listOf("ACCOUNTANT", "SYSTEM_ADMIN", "STORE_OWNER", "OPERATIONS_STAFF", "WAREHOUSE_MANAGER")) {
            withRole(role) { scenario ->
                scenario.onActivity { activity ->
                    val fragment = activity.supportFragmentManager.findFragmentById(R.id.fragmentContainer) as OutboundOrderFragment
                    val document = OutboundDocument("PX-UI", "DS-UI", "UI dealer", "Address", "2026-12-13", "A", "B", "C",
                        "Carrier", "Tracking", "", emptyList(), emptyList())
                    OutboundOrderFragment::class.java.getDeclaredMethod("showDocument", OutboundDocument::class.java)
                        .apply { isAccessible = true }.invoke(fragment, document)
                }
                if (role in setOf("OPERATIONS_STAFF", "WAREHOUSE_MANAGER"))
                    onView(withText("In / Lưu PDF")).inRoot(isDialog()).check(matches(isDisplayed()))
                else onView(withText("In / Lưu PDF")).inRoot(isDialog()).check(doesNotExist())
            }
        }
    }

    @Test fun emptySerialShowsFieldErrorAndRedTint() {
        withRole("OPERATIONS_STAFF") { scenario ->
            scenario.onActivity { activity ->
                val fragment = activity.supportFragmentManager.findFragmentById(R.id.fragmentContainer) as OutboundOrderFragment
                val order = DatabaseSeeder.sampleOrders.first().copy(orderCode = "SCAN-UI", status = "PACKING")
                val picks = listOf(OutboundPick("SCAN-1", "SKU", "Watch", "K1-A2", "2026-12-01", 50.0, 1))
                OutboundOrderFragment::class.java.getDeclaredMethod("showPicking", OutboundOrderEntity::class.java, List::class.java, List::class.java)
                    .apply { isAccessible = true }.invoke(fragment, order, picks, emptyList<String>())
            }
            onView(withText("Thêm mã Serial")).inRoot(isDialog()).perform(scrollTo(), click())
            onView(allOf(isAssignableFrom(EditText::class.java), withInputType(android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS)))
                .inRoot(isDialog()).check { view, error ->
                    if (error != null) throw error
                    val input = view as EditText
                    assertNotNull(input.error)
                    assertEquals(Color.RED, input.backgroundTintList!!.defaultColor)
                }
        }
    }

    @Test fun staffCanReadDraftButOnlyFinanceSeesDecisionAction() {
        for (role in listOf("OPERATIONS_STAFF", "ACCOUNTANT")) {
            withRole(role) { scenario ->
                scenario.onActivity { activity ->
                    val fragment = activity.supportFragmentManager.findFragmentById(R.id.fragmentContainer) as OutboundOrderFragment
                    val draft = OutboundReceiptDraft("PTN-UI", "DEALER", "UI dealer", 50.0, "TIEN_MAT", "REF-UI", "Evidence", "Staff", "2026-12-13")
                    val entry = OutboundHistoryEntry(draft.code, draft.createdAt, "Phiếu thu nháp", null, draft.reference, "Chưa ghi sổ", receiptDraft = draft)
                    OutboundOrderFragment::class.java.getDeclaredMethod("showHistory", OutboundDealerHistory::class.java)
                        .apply { isAccessible = true }.invoke(fragment, OutboundDealerHistory(draft.dealerName, listOf(entry), draft.dealerId))
                }
                onView(withText(containsString("Phiếu thu nháp · PTN-UI"))).inRoot(isDialog()).perform(scrollTo(), click())
                if (role == "ACCOUNTANT") onView(withText("Duyệt / Từ chối")).inRoot(isDialog()).check(matches(isDisplayed()))
                else onView(withText("Duyệt / Từ chối")).inRoot(isDialog()).check(doesNotExist())
            }
        }
    }
}
