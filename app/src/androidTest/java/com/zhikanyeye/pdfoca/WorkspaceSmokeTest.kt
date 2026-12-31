package com.zhikanyeye.pdfoca

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.core.content.FileProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.*
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.zhikanyeye.pdfoca.documents.RecentDocumentStore
import com.zhikanyeye.pdfoca.ocr.OfflineOcr
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class WorkspaceSmokeTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private val output get() = context.getExternalFilesDir("ui-review")!!.apply { mkdirs() }

    private fun sample(): Bitmap = Bitmap.createBitmap(1200, 1600, Bitmap.Config.ARGB_8888).apply {
        Canvas(this).apply {
            drawColor(Color.WHITE)
            val heading = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 70f }
            drawText("文档文字识别", 90f, 180f, heading)
            heading.textSize = 54f
            drawText("PDF OCA 2026", 90f, 300f, heading)
            heading.textSize = 34f
            drawText("阅读与页面整理", 90f, 430f, heading)
            drawText("Document review and page management", 90f, 510f, heading)
            drawText("1234567890", 90f, 620f, heading)
        }
    }

    @Test fun offlineChineseAndEnglishModelRuns() = runBlocking {
        val engine = OfflineOcr.create(context, true)
        val image = sample()
        try {
            val result = engine.recognize(image)
            val text = result.results.joinToString("\n") { it.text }
            File(output, "ocr-smoke.txt").writeText(text + "\nTime ${result.totalTimeMs} ms\n")
            assertTrue("Chinese sample was not recognized: $text", text.contains("文档"))
            assertTrue("Numeric sample was not recognized: $text", text.contains("2026"))
        } finally { image.recycle(); engine.close() }
    }

    @Test fun workshopProducesReadableCopies() = runBlocking {
        checkWorkshopExports(context, File(context.cacheDir, "workshop-tests"), nativeRendering = true)
    }

    @Test fun documentWorkspacesRenderAndNavigate() {
        device.wakeUp()
        device.executeShellCommand("wm dismiss-keyguard")
        device.pressHome()
        PDFBoxResourceLoader.init(context)
        val folder = File(context.cacheDir, "samples").apply { mkdirs() }
        val sampleFile = File(folder, "项目文档示例.pdf")
        val bitmap = sample()
        PDDocument().use { doc ->
            repeat(3) {
                val page = PDPage(PDRectangle.A4)
                doc.addPage(page)
                val image = LosslessFactory.createFromImage(doc, bitmap)
                PDPageContentStream(doc, page).use { stream -> stream.drawImage(image, 0f, 0f, page.mediaBox.width, page.mediaBox.height) }
            }
            doc.save(sampleFile)
        }
        bitmap.recycle()
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", sampleFile)
        RecentDocumentStore(context).remember(uri)
        ActivityScenario.launch(MainActivity::class.java).use {
            waitText("你的文档")
            capture("01-home")
            clickText("文件"); waitText("我的文档"); capture("02-files")
            clickText("工具"); waitText("所有工具"); capture("03-tools")
            clickTool("PDF 文字识别"); waitText("让扫描文字变得可编辑"); capture("04-ocr")
            device.pressBack(); waitText("工具")
            clickTool("合并 PDF"); waitText("把多份文档合为一份"); capture("05-merge")
            device.pressBack(); waitText("工具")
            clickTool("图片转 PDF"); waitText("把图片整理成一份文档"); capture("06-images-to-pdf")
            device.pressBack()
            clickText("首页"); waitText("你的文档")
            clickText("项目文档示例.pdf"); waitText("页面"); capture("07-reader")
            clickText("工具"); waitText("文档工具"); capture("07a-reader-tools")
            clickText("文档"); clickText("压缩 PDF")
            waitText("处理并保存"); waitText("项目文档示例.pdf")
            capture("07b-reader-compress")
            device.pressBack(); waitText("页面")
            clickText("工具"); waitText("文档工具"); clickText("快捷栏")
            waitText("编辑快捷栏"); clickText("文档"); clickText("压缩 PDF")
            capture("07c-custom-shortcuts")
            clickText("完成"); waitText("压缩"); clickText("压缩"); waitText("处理并保存")
            device.pressBack(); waitText("压缩")
            clickText("工具"); waitText("文档工具"); clickText("快捷栏")
            clickText("恢复默认"); clickText("完成"); waitText("页面")
            device.wait(Until.findObject(By.desc("更多阅读选项")), 15000).click()
            clickText("专注阅读")
            assertTrue(device.wait(Until.hasObject(By.desc("退出专注阅读")), 15000))
            capture("07d-focus")
            device.pressBack(); waitText("页面")
            device.wait(Until.findObject(By.desc("更多阅读选项")), 15000).click()
            clickText("翻页方式"); clickText("横向双页")
            waitText("第 1 页 · 共 3 页")
            capture("07e-spread")
            val right = device.wait(Until.findObject(By.desc("第 2 页预览 1")), 15000)
            right.click()
            waitText("第 2 页 · 共 3 页")
            device.wait(Until.findObject(By.desc("更多阅读选项")), 15000).click()
            clickText("翻页方式"); clickText("横向单页")
            waitText("第 2 页 · 共 3 页")
            device.swipe(device.displayWidth * 4 / 5, device.displayHeight / 2,
                device.displayWidth / 5, device.displayHeight / 2, 18)
            waitText("第 3 页 · 共 3 页")
            device.wait(Until.findObject(By.desc("更多阅读选项")), 15000).click()
            clickText("翻页方式"); clickText("纵向连续")
            waitText("第 3 页 · 共 3 页")
            clickText("编辑"); waitText("点选原文")
            clickText("添加页码"); waitText("另存为 PDF")
            waitText("左上")
            capture("07f-number")
            device.pressBack(); waitText("页面")
            clickText("页面"); waitText("整理页面"); capture("08-organizer")
            val firstPage = device.wait(Until.findObject(By.desc("第 1 页")), 15000).visibleCenter
            val secondPage = device.wait(Until.findObject(By.desc("第 2 页")), 15000).visibleCenter
            device.drag(firstPage.x, firstPage.y, secondPage.x, secondPage.y, 30)
            device.waitForIdle(1200)
            device.pressBack(); waitText("更改待保存")
            device.wait(Until.findObject(By.desc("撤销编辑")), 15000).click()
            waitText("已保存")
            clickText("页面"); waitText("整理页面")
            clickText("输入页序")
            device.wait(Until.findObject(By.clazz("android.widget.EditText")), 15000).text = "3,1,1"
            waitText("移除 1 页并应用")
            capture("08a-reorder")
            clickText("移除 1 页并应用")
            waitText("整理页面")
            device.pressBack(); waitText("更改待保存")
            clickText("工具"); waitText("文档工具"); clickText("文档"); clickText("合并 PDF")
            waitText("另存并继续"); clickText("使用原文件")
            waitText("添加要合并的 PDF")
            device.pressBack(); waitText("更改待保存")
            device.wait(Until.findObject(By.desc("撤销编辑")), 15000).click()
            waitText("已保存")
            clickText("页面"); waitText("整理页面")
            device.pressBack(); waitText("页面")
            clickText("分割"); waitText("裁剪与分割"); capture("09-split")
            device.pressBack(); waitText("页面"); device.pressBack(); waitText("你的文档")
            clickText("项目文档示例.pdf")
            waitText("页面")
            clickText("项目文档示例.pdf")
            clickText("末页")
            clickText("跳转")
            waitText("第 3 页 · 共 3 页")
            device.pressBack()
            waitText("你的文档")
            clickText("项目文档示例.pdf")
            waitText("第 3 页 · 共 3 页")
            device.pressBack()
            waitText("你的文档")
            device.wait(Until.findObject(By.desc("文件操作")), 15000).click()
            clickText("页面标注")
            waitText("在页面上拖出标注范围，可沿页边滚动。")
            device.findObject(By.desc("取消标注")).click()
            waitText("第 3 页 · 共 3 页")
            device.pressBack()
            waitText("你的文档")
            device.findObject(By.desc("设置")).click(); waitText("识别偏好"); capture("10-settings")
        }
    }

    private fun waitText(text: String) {
        val found = device.wait(Until.hasObject(By.text(text)), 90000)
        if (!found) device.takeScreenshot(File(output, "failure.png"))
        assertTrue("Missing screen text: $text", found)
        device.waitForIdle(1000)
    }
    private fun clickText(text: String) {
        val node = device.wait(Until.findObject(By.text(text)), 15000)
        assertNotNull("Missing action: $text", node)
        node.click()
    }
    private fun clickTool(text: String) {
        for (direction in listOf(1, -1)) {
            repeat(40) {
                val node = device.findObject(By.text(text))
                if (node != null && node.visibleBounds.centerY() in device.displayHeight / 4..device.displayHeight * 3 / 4) { node.click(); return }
                val x = device.displayWidth / 2
                val top = device.displayHeight * 3 / 8
                val bottom = device.displayHeight * 5 / 8
                device.swipe(x, if (direction == 1) bottom else top, x, if (direction == 1) top else bottom, 20)
                device.waitForIdle(500)
                Thread.sleep(1500) // Let the grid finish its fling before tapping a card.
            }
        }
        fail("Missing tool: $text")
    }
    private fun capture(name: String) {
        device.waitForIdle(1500)
        assertTrue(device.takeScreenshot(File(output, "$name.png")))
    }
}
