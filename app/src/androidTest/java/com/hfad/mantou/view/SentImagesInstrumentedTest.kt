package com.hfad.mantou.view

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.view.View
import android.widget.ImageView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.Espresso.pressBack
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.swipeLeft
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withContentDescription
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.hfad.mantou.R
import com.hfad.mantou.data.database.AppDatabase
import com.hfad.mantou.data.repository.ChatRepository
import com.hfad.mantou.service.HarnessForegroundService
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.hamcrest.Matchers.allOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class SentImagesInstrumentedTest {
    @Test
    fun restoredAlbumShowsThreeAndSwipesWithoutChangingPages() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val repository = ChatRepository(AppDatabase.getDatabase(context).chatDao())
        val session = repository.createSession("多图消息测试")
        val files = List(5) { File.createTempFile("photo-$it-", ".png", context.cacheDir) }
        try {
            val colors = listOf("#417AC2", "#348978", "#CD6848", "#7456AD", "#B94D7A")
            files.forEachIndexed { index, file ->
                val bitmap = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.WHITE
                    textSize = 72f
                    textAlign = Paint.Align.CENTER
                }
                Canvas(bitmap).apply {
                    drawColor(Color.parseColor(colors[index]))
                    drawText("${index + 1}", 128f, 152f, paint)
                }
                file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                bitmap.recycle()
            }
            val paths = files.map { Uri.fromFile(it).toString() }
            repository.sendUserMessage(session, "帮我看看这组配色")
            repository.addAssistantMessage(session, "好呀，把图片发给我吧。")
            repository.sendUserMessage(session, "这五种颜色里，哪种更适合做首页背景？", paths)
            assertEquals(paths, repository.getMessagesBySessionIdOnce(session).last().imagePaths)
            val intent = Intent(context, MainActivity::class.java)
                .putExtra(HarnessForegroundService.EXTRA_SESSION_ID, session)
            ActivityScenario.launch<MainActivity>(intent).use { scenario ->
                fun MainActivity.strip() = findViewById<RecyclerView>(R.id.rvChat)
                    .findViewHolderForAdapterPosition(2)?.itemView?.findViewById<SentImageStrip>(R.id.rvSentImages)
                withTimeout(20_000) {
                    var ready = false
                    while (!ready) {
                        scenario.onActivity { activity ->
                            val row = activity.strip()
                            ready = row != null && row.childCount >= 3 &&
                                (row.getChildAt(2) as ImageView).drawable != null
                        }
                        if (!ready) delay(100)
                    }
                }
                scenario.onActivity { activity ->
                    val row = requireNotNull(activity.strip())
                    assertEquals(5, row.adapter?.itemCount)
                    assertEquals(2, (row.layoutManager as LinearLayoutManager).findLastCompletelyVisibleItemPosition())
                    assertEquals(row.width, row.getChildAt(2).right)
                    assertTrue(row.canScrollHorizontally(1))
                }
                onView(allOf(withId(R.id.rvSentImages), isDisplayed())).perform(swipeLeft())
                scenario.onActivity { activity ->
                    val row = requireNotNull(activity.strip())
                    assertTrue(activity.findViewById<View>(R.id.chatTab).isSelected)
                    assertEquals(4, (row.layoutManager as LinearLayoutManager).findLastCompletelyVisibleItemPosition())
                }
                onView(withContentDescription("查看图片，当前第 5 张，共 5 张")).perform(click())
                onView(withContentDescription(R.string.dialog_image_preview)).check(matches(isDisplayed()))
                pressBack()
            }
        } finally {
            repository.deleteSession(session)
            files.forEach { it.delete() }
        }
        Unit
    }
}
