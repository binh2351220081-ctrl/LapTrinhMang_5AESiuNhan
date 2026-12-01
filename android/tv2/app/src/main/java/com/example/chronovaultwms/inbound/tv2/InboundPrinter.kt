package com.example.chronovaultwms.inbound.tv2

import android.app.Activity
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.*
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.io.FileOutputStream
import kotlin.math.ceil
import kotlin.math.max

/** Android Print supports Save as PDF, selected page ranges and arbitrarily long Serial lists. */
object InboundPrinter {
    fun print(activity: Activity,reference: String,title: String,content: String) {
        val manager=activity.getSystemService(Activity.PRINT_SERVICE) as PrintManager
        manager.print(reference,object: PrintDocumentAdapter() {
            private val paint=TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize=11f; color=Color.rgb(25,40,60) }
            private val layout=StaticLayout.Builder.obtain(content,0,content.length,paint,515)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false).setLineSpacing(3f,1f).build()
            private val linesPerPage=45
            private val pages=max(1,ceil(layout.lineCount.toDouble()/linesPerPage).toInt())
            override fun onLayout(old: PrintAttributes?,new: PrintAttributes?,cancel: CancellationSignal,
                callback: LayoutResultCallback,extras: Bundle?) {
                if(cancel.isCanceled) callback.onLayoutCancelled()
                else callback.onLayoutFinished(PrintDocumentInfo.Builder(reference+".pdf")
                    .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).setPageCount(pages).build(),true)
            }
            override fun onWrite(ranges: Array<out PageRange>,destination: ParcelFileDescriptor,
                cancellation: CancellationSignal,callback: WriteResultCallback) {
                Thread {
                    val document=PdfDocument()
                    try {
                        val written=mutableListOf<PageRange>()
                        for(i in 0 until pages) {
                            if(cancellation.isCanceled) { callback.onWriteCancelled();return@Thread }
                            if(ranges.none { i in it.start..it.end }) continue
                            val page=document.startPage(PdfDocument.PageInfo.Builder(595,842,i+1).create())
                            val canvas=page.canvas
                            val header=Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize=18f;color=Color.rgb(20,39,63) }
                            canvas.drawText(title,40f,40f,header)
                            header.textSize=10f
                            canvas.drawText("CHRONOVAULT • QUẢN LÝ KHO • Thành viên 2 / Nguyễn Đắc Quân",40f,59f,header)
                            val first=i*linesPerPage
                            val end=minOf(layout.lineCount,(i+1)*linesPerPage)
                            val top=layout.getLineTop(first).toFloat()
                            val bottom=layout.getLineBottom(end-1).toFloat()
                            canvas.save();canvas.clipRect(40f,80f,555f,80f+bottom-top)
                            canvas.translate(40f,80f-top);layout.draw(canvas);canvas.restore()
                            canvas.drawText(reference+"  •  "+(i+1)+"/"+pages,40f,814f,header)
                            document.finishPage(page);written.add(PageRange(i,i))
                        }
                        if(cancellation.isCanceled) { callback.onWriteCancelled();return@Thread }
                        FileOutputStream(destination.fileDescriptor).use { document.writeTo(it) }
                        callback.onWriteFinished(written.toTypedArray())
                    } catch(e: Exception) { callback.onWriteFailed("Chưa tạo được chứng từ. Vui lòng kiểm tra nơi lưu và thử lại.") }
                    finally { document.close() }
                }.start()
            }
        },PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4)
            .setColorMode(PrintAttributes.COLOR_MODE_COLOR).build())
    }
}
