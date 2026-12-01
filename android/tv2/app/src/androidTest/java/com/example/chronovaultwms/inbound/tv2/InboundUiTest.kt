package com.example.chronovaultwms.inbound.tv2

import android.content.Intent
import android.graphics.Bitmap
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.Espresso.closeSoftKeyboard
import androidx.test.espresso.action.ViewActions.*
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.hamcrest.Matchers.allOf
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class InboundUiTest {
    private fun contains(view: View,text: String): Boolean =
        (view is TextView && view.text.toString().contains(text)) ||
            (view is ViewGroup && (0 until view.childCount).any { contains(view.getChildAt(it),text) })
    private fun awaitText(s: ActivityScenario<InboundActivity>, text: String) {
        val until=System.currentTimeMillis()+15000
        while(System.currentTimeMillis()<until) {
            var found=false
            s.onActivity { found=contains(it.window.decorView,text) }
            if(found) return
            Thread.sleep(100)
        }
        error("UI did not show: $text")
    }

    private fun assertVietnameseLabels(s: ActivityScenario<InboundActivity>) {
        val forbidden=Regex("\\b(NCC|MST|SKU|Serial|OPERATIONS_STAFF|DRAFT|APPROVED|CANCELLED|ACTIVE|SUSPENDED)\\b")
        fun check(v: View) {
            if(v is TextView && v !is EditText)
                org.junit.Assert.assertFalse("Chưa Việt hóa: "+v.text,forbidden.containsMatchIn(v.text.toString()))
            if(v is ViewGroup) (0 until v.childCount).forEach { check(v.getChildAt(it)) }
        }
        s.onActivity { check(it.window.decorView) }
    }
    @Test fun quanCanLoginAndKeepSessionThroughRotation() {
        val intent=Intent(ApplicationProvider.getApplicationContext(),InboundActivity::class.java)
        ActivityScenario.launch<InboundActivity>(intent).use { s ->
            awaitText(s,"Đăng nhập nghiệp vụ")
            onView(allOf(isAssignableFrom(EditText::class.java),withInputType(129))).perform(replaceText("123"))
            closeSoftKeyboard()
            onView(withText("Đăng nhập")).perform(scrollTo(),click())
            awaitText(s,"Nguyễn Đắc Quân • Nhân viên nhập và xuất kho")
            onView(withText("+ Tạo phiếu nhập")).check(matches(isDisplayed()))
            assertVietnameseLabels(s)
            onView(withText("Nhà cung cấp")).perform(click())
            awaitText(s,"Tìm nhà cung cấp theo mã, tên, mã số thuế, điện thoại")
            assertVietnameseLabels(s)
            onView(withText("Phiếu nhập")).perform(click())
            awaitText(s,"+ Tạo phiếu nhập")
            s.recreate()
            awaitText(s,"Nguyễn Đắc Quân • Nhân viên nhập và xuất kho")
            val instrumentation=InstrumentationRegistry.getInstrumentation()
            instrumentation.uiAutomation.takeScreenshot()?.let { bitmap ->
                val file=File(instrumentation.targetContext.getExternalFilesDir(null),"tv2-quan-screen.png")
                file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) }
                bitmap.recycle()
            }
        }
    }
}
