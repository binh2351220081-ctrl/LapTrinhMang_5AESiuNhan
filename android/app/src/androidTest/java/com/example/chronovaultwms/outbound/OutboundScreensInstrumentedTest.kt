package com.example.chronovaultwms.outbound

import android.content.Context
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.scrollTo
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.isEnabled
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.MutableLiveData
import com.example.chronovaultwms.core.database.DatabaseSeeder
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.chronovaultwms.MainActivity
import com.example.chronovaultwms.R
import com.example.chronovaultwms.core.auth.SessionManager
import com.example.chronovaultwms.core.database.OutboundOrderEntity
import org.hamcrest.Matchers.containsString
import org.hamcrest.Matchers.not
import org.junit.Test
import org.junit.runner.RunWith

/** Read-only screen smoke test. Restores the original login preferences and never saves test forms. */
@RunWith(AndroidJUnit4::class)
class OutboundScreensInstrumentedTest {
    @Test fun tradeTermsAndHistoryDialogsRenderAndHistoryOpensDetails() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val preferences = context.getSharedPreferences("chronovault_session", Context.MODE_PRIVATE)
        val original = preferences.all.toMap()
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    SessionManager(activity).saveSession("TV3_UI_TEST", "tv3-ui", "TV3 UI", "STORE_OWNER")
                    activity.onUserAuthenticated("STORE_OWNER", "tv3-ui")
                    activity.navigateToTab(R.id.nav_outbound)
                    activity.supportFragmentManager.executePendingTransactions()
                    val fragment = activity.supportFragmentManager.findFragmentById(R.id.fragmentContainer) as OutboundOrderFragment
                    OutboundOrderFragment::class.java.getDeclaredMethod("showTradeTerms", String::class.java, OutboundOrderEntity::class.java)
                        .apply { isAccessible = true }.invoke(fragment, "UI-TEST", null)
                }
                onView(withText("Điều khoản hợp đồng đại lý")).check(matches(isDisplayed()))
                onView(withText(containsString("Hạn thanh toán từ ngày"))).check(matches(isDisplayed()))
                onView(withText("Cọc bắt buộc (%)")).check(matches(isDisplayed()))
                onView(withText("Cam kết / điều khoản bảo hành *")).perform(scrollTo()).check(matches(isDisplayed()))
                onView(withText("Đóng")).perform(click())
                scenario.onActivity { activity ->
                    val fragment = activity.supportFragmentManager.findFragmentById(R.id.fragmentContainer) as OutboundOrderFragment
                    val history = OutboundDealerHistory("UI Test", listOf(OutboundHistoryEntry(
                        "PT-UI-TEST", "2026-12-13 09:00", "Thu nợ", 100.0, "UNC-UI-TEST", "Chi tiết thanh toán thử nghiệm")))
                    OutboundOrderFragment::class.java.getDeclaredMethod("showHistory", OutboundDealerHistory::class.java)
                        .apply { isAccessible = true }.invoke(fragment, history)
                }
                onView(withText("Lịch sử · UI Test")).check(matches(isDisplayed()))
                onView(withText(containsString("Thu nợ · PT-UI-TEST"))).perform(scrollTo(), click())
                onView(withText("PT-UI-TEST")).check(matches(isDisplayed()))
                onView(withText(containsString("UNC-UI-TEST"))).check(matches(isDisplayed()))
                onView(withId(android.R.id.button1)).perform(click())
                onView(withId(android.R.id.button1)).perform(click())
                val order = DatabaseSeeder.sampleOrders.first().copy(orderCode = "UI-CREDIT-GATE", status = "DRAFT")
                val blocked = OutboundState(emptyList(), emptyList(), listOf(order), emptyList(),
                    approvalIssues = mapOf(order.orderCode to "Vượt hạn mức tín dụng"))
                scenario.onActivity { activity ->
                    val fragment = activity.supportFragmentManager.findFragmentById(R.id.fragmentContainer) as OutboundOrderFragment
                    val model = ViewModelProvider(fragment)[OutboundViewModel::class.java]
                    @Suppress("UNCHECKED_CAST")
                    val state = OutboundViewModel::class.java.getDeclaredField("mutableState").apply { isAccessible = true }.get(model) as MutableLiveData<OutboundState>
                    state.value = blocked
                    OutboundOrderFragment::class.java.getDeclaredMethod("showOrder", OutboundOrderEntity::class.java)
                        .apply { isAccessible = true }.invoke(fragment, order)
                }
                onView(withId(android.R.id.button1)).inRoot(isDialog()).check(matches(not(isEnabled())))
                scenario.onActivity { activity ->
                    val fragment = activity.supportFragmentManager.findFragmentById(R.id.fragmentContainer) as OutboundOrderFragment
                    val model = ViewModelProvider(fragment)[OutboundViewModel::class.java]
                    @Suppress("UNCHECKED_CAST")
                    val state = OutboundViewModel::class.java.getDeclaredField("mutableState").apply { isAccessible = true }.get(model) as MutableLiveData<OutboundState>
                    state.value = blocked.copy(approvalIssues = emptyMap())
                }
                onView(withId(android.R.id.button1)).inRoot(isDialog()).check(matches(isEnabled()))
            }
        } finally {
            preferences.edit().clear().also { edit ->
                original.forEach { (key, value) -> when (value) {
                    is String -> edit.putString(key, value)
                    is Boolean -> edit.putBoolean(key, value)
                    is Int -> edit.putInt(key, value)
                    is Long -> edit.putLong(key, value)
                    is Float -> edit.putFloat(key, value)
                    is Set<*> -> edit.putStringSet(key, value.filterIsInstance<String>().toSet())
                } }
            }.commit()
        }
    }
}
