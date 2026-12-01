package com.example.chronovaultwms.inbound.tv2

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.addTextChangedListener
import androidx.lifecycle.lifecycleScope
import com.example.chronovaultwms.MainActivity
import com.example.chronovaultwms.core.database.*
import com.example.chronovaultwms.outbound.*
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.google.gson.Gson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** TV2 entry point, added without changing the legacy screens or manifest. */
class InboundActivity : AppCompatActivity() {
    private lateinit var repo: InboundRepository
    private lateinit var root: LinearLayout
    private lateinit var body: LinearLayout
    private var user: UserEntity? = null
    private var userNames: Map<String,String> = emptyMap()
    private fun userLabel(id: String) = if(id.isBlank()) "Chưa có" else userNames[id] ?: id
    private var tab="Phiếu nhập"
    private var busy=false
    private var editing: Receipt? = null
    private var captureDraft: (() -> Receipt)? = null
    private val navy=Color.rgb(20,39,63)
    private val blue=Color.rgb(32,86,164)
    private val muted=Color.rgb(94,110,130)
    private val gson=Gson()
    private val day=DateTimeFormatter.ofPattern("dd/MM/yyyy")
    override fun onCreate(state: Bundle?) {
        androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.forLanguageTags("vi"))
        super.onCreate(state)
        repo=InboundRepository(ChronoVaultDatabase.getInstance(this))
        onBackPressedDispatcher.addCallback(this,object: OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if(editing!=null) AlertDialog.Builder(this@InboundActivity).setTitle("Rời phiếu nhập?")
                    .setMessage("Các thay đổi chưa bấm Lưu nháp sẽ không được ghi nhận.")
                    .setNegativeButton("Ở lại",null).setPositiveButton("Rời phiếu") { _,_->editing=null;captureDraft=null;home() }.show()
                else if(user!=null) home() else finish()
            }
        })
        page("Đang mở phân hệ nhập kho","Nguyễn Đắc Quân • thành viên 2")
        task {
            withContext(Dispatchers.IO) {
                val db=repo.db
                DatabaseSeeder.checkAndSeed(db.productDao(),db.serialDao(),db.userDao(),db.auditLogDao())
            }
            repo.initialize()
            userNames=withContext(Dispatchers.IO) { repo.db.userDao().getAllUsers().associate { it.userId to InboundVietnamese.person(it.fullName) } }
            val oldId=state?.getString("user")
            user=if(oldId!=null) withContext(Dispatchers.IO) { repo.db.userDao().getUserById(oldId)?.takeIf { it.status=="ACTIVE" } } else null
            val saved=state?.getString("draft")
            if(user!=null && saved!=null) receiptEditor(gson.fromJson(saved,Receipt::class.java))
            else if(user!=null) home() else login()
        }
    }
    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        user?.let { out.putString("user",it.userId) }
        runCatching { captureDraft?.invoke() ?: editing }.getOrNull()?.let { out.putString("draft",gson.toJson(it)) }
    }
    private fun dp(v: Int)=(v*resources.displayMetrics.density).toInt()
    private fun box()=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL;setPadding(dp(16),dp(8),dp(16),dp(8)) }
    private fun bg(color: Int)=GradientDrawable().apply { setColor(color);cornerRadius=dp(14).toFloat() }
    private fun text(parent: LinearLayout, value: String, size: Float=15f, color: Int=navy): TextView =
        TextView(this).apply { text=value;textSize=size;setTextColor(color);setPadding(0,dp(5),0,dp(5));parent.addView(this) }
    private fun button(parent: LinearLayout, label: String, action: ()->Unit): Button =
        Button(this).apply { text=label;isAllCaps=false;setTextColor(Color.WHITE);background=bg(blue);elevation=0f;minHeight=dp(48);
            parent.addView(this,LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(6);bottomMargin=dp(3) });setOnClickListener { if(!busy) action() } }
    private fun input(parent: LinearLayout,label: String,value: String="",multiline: Boolean=false,number: Boolean=false): EditText {
        text(parent,label,13f,muted)
        return EditText(this).apply {
            setText(value);textSize=15f;setTextColor(navy);setPadding(dp(12),dp(9),dp(12),dp(9))
            background=bg(Color.rgb(239,243,248))
            inputType=if(number) InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL else
                InputType.TYPE_CLASS_TEXT or (if(multiline) InputType.TYPE_TEXT_FLAG_MULTI_LINE else InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
            if(multiline) { minLines=3;gravity=android.view.Gravity.TOP } else setSingleLine(true)
            parent.addView(this,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(8) })
        }
    }
    private fun pick(parent: LinearLayout,label: String,items: List<String>,selected: Int=0): Spinner {
        text(parent,label,13f,muted)
        return Spinner(this).apply {
            adapter=ArrayAdapter(this@InboundActivity,android.R.layout.simple_spinner_dropdown_item,items)
            if(items.isNotEmpty()) setSelection(selected.coerceIn(0,items.lastIndex))
            parent.addView(this,LinearLayout.LayoutParams(-1,dp(52)))
        }
    }
    private fun card(parent: LinearLayout=body, title: String, detail: String): LinearLayout =
        box().apply {
            background=bg(Color.WHITE)
            parent.addView(this,LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(10) })
            text(this,title,18f).setTypeface(null,Typeface.BOLD);text(this,detail,14f,muted)
        }
    private fun page(title: String,subtitle: String) {
        root=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL;setBackgroundColor(navy) }
        val head=box().apply { setBackgroundColor(navy) }
        text(head,"CHRONOVAULT  /  NHẬP KHO",12f,Color.rgb(223,192,127))
        text(head,title,23f,Color.WHITE).setTypeface(null,Typeface.BOLD)
        text(head,subtitle,13f,Color.rgb(194,207,224));root.addView(head)
        body=box()
        root.addView(ScrollView(this).apply { isFillViewport=true;setBackgroundColor(Color.rgb(242,245,249));addView(body) },LinearLayout.LayoutParams(-1,0,1f))
        ViewCompat.setOnApplyWindowInsetsListener(root) { v,ins ->
            val bars=ins.getInsets(WindowInsetsCompat.Type.systemBars());v.setPadding(bars.left,bars.top,bars.right,bars.bottom);ins
        }
        setContentView(root)
        ViewCompat.requestApplyInsets(root)
    }
    private fun message(s: String) { AlertDialog.Builder(this).setTitle("Thông báo").setMessage(s).setPositiveButton("Đóng",null).show() }
    private fun task(block: suspend ()->Unit) {
        if(busy) return
        busy=true
        lifecycleScope.launch {
            try { block() } catch(e: CancellationException) { throw e }
            catch(e: Exception) { message(InboundVietnamese.error(e)) }
            finally { busy=false }
        }
    }
    private fun dialog(title: String,form: LinearLayout,label: String="Lưu",save: suspend ()->Unit) {
        val d=AlertDialog.Builder(this).setTitle(title).setView(ScrollView(this).apply { addView(form) })
            .setNegativeButton("Đóng",null).setPositiveButton(label,null).create()
        d.setOnShowListener { d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            if(!busy) task { save();d.dismiss() }
        } };d.show()
    }
    private fun confirm(title: String,detail: String,action: suspend ()->Unit) {
        AlertDialog.Builder(this).setTitle(title).setMessage(detail).setNegativeButton("Quay lại",null)
            .setPositiveButton("Xác nhận") { _,_->task { action() } }.show()
    }
    private fun reason(title: String,action: suspend (String)->Unit) {
        val f=box();val why=input(f,"Lý do bắt buộc",multiline=true)
        dialog(title,f) { require(why.text.isNotBlank()) { "Cần nhập lý do." };action(why.text.toString().trim()) }
    }
    private fun login() {
        editing=null;captureDraft=null
        page("Nhà cung cấp và nhập kho","Thành viên 2 • Nguyễn Đắc Quân")
        val c=card(title="Đăng nhập nghiệp vụ",detail="Dùng tài khoản nội bộ đã được cấp. Quyền duyệt và quyền nhập liệu được kiểm tra riêng.")
        val name=input(c,"Tên đăng nhập","quan_inbound")
        val password=input(c,"Mật khẩu").apply { inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD }
        button(c,"Đăng nhập") { task { user=repo.login(name.text.toString(),password.text.toString());home() } }
        text(body,"Tài khoản mẫu: Quân lập phiếu; kế toán đối soát; thủ kho nhận hàng; chủ cửa hàng duyệt trả hàng.",13f,muted)
    }
    private fun home() {
        editing=null;captureDraft=null
        val u=user ?: return login()
        page("Nhà cung cấp và nhập kho",InboundVietnamese.person(u.fullName)+" • "+InboundVietnamese.role(u.role))
        val navigation=GridLayout(this).apply {
            columnCount=2;setPadding(dp(8),dp(4),dp(8),dp(4));setBackgroundColor(Color.WHITE)
        }
        listOf("Phiếu nhập","Nhà cung cấp","Phiếu chi","Trả hàng nhà cung cấp","Nhật ký hoạt động").forEachIndexed { index,label ->
            Button(this).apply {
                text=label;isAllCaps=false;textSize=13f;maxLines=2;minHeight=dp(48)
                setTextColor(if(tab==label) blue else muted)
                background=bg(if(tab==label) Color.rgb(230,239,253) else Color.WHITE);elevation=0f
                navigation.addView(this,GridLayout.LayoutParams().apply {
                    width=0;height=ViewGroup.LayoutParams.WRAP_CONTENT
                    rowSpec=GridLayout.spec(index/2);columnSpec=GridLayout.spec(index%2,1f)
                    setMargins(dp(3),dp(2),dp(3),dp(2))
                })
                setOnClickListener { if(!busy) { tab=label;home() } }
            }
        }
        root.addView(navigation,1)
        val target=body
        lifecycleScope.launch {
            try {
                val suppliers=repo.suppliers();val debts=repo.balances();val receipts=repo.receipts()
                if(body!==target) return@launch
                val totalDebt=debts.values.sum()
                text(body,"Nhà cung cấp: "+suppliers.size+"     Phiếu nhập nháp: "+receipts.count { it.status=="DRAFT" },15f)
                text(body,"Tiền còn phải trả nhà cung cấp: "+InboundRules.amount(totalDebt),20f,blue).setTypeface(null,Typeface.BOLD)
                when(tab) {
                    "Phiếu nhập" -> receiptsScreen(receipts,suppliers)
                    "Nhà cung cấp" -> suppliersScreen(suppliers,debts)
                    "Phiếu chi" -> paymentsScreen(repo.payments(),suppliers)
                    "Trả hàng nhà cung cấp" -> returnsScreen(repo.returns(),suppliers)
                    else -> {
                        button(body,"Đồng bộ nhật ký với máy chủ") { sync() }
                        val logs=withContext(Dispatchers.IO) { repo.db.auditLogDao().getAllLogs().filter { it.action.startsWith("TV2_") } }
                        logs.forEach { card(title=InboundVietnamese.action(it.action)+" • "+it.timestamp,detail=InboundVietnamese.person(it.actorName)+"\n"+it.details.replace("NCC","nhà cung cấp").replace("Serial","số sê-ri")) }
                        if(logs.isEmpty()) text(body,"Chưa có thao tác thành viên 2.")
                    }
                }
                button(body,"Mở các phân hệ hiện có") { startActivity(Intent(this@InboundActivity,MainActivity::class.java)) }
                button(body,"Đổi tài khoản / Đăng xuất") { user=null;login() }
            } catch(e: CancellationException) { throw e } catch(e: Exception) { if(body===target) message(InboundVietnamese.error(e)) }
        }
    }
    private fun suppliersScreen(suppliers: List<Supplier>,debts: Map<String,Long>) {
        if(InboundRules.allowed(user!!.role,"SUPPLIER")) button(body,"+ Thêm nhà cung cấp") { supplierEditor(null) }
        val query=input(body,"Tìm nhà cung cấp theo mã, tên, mã số thuế, điện thoại")
        val status=pick(body,"Trạng thái",listOf("Tất cả","ACTIVE","SUSPENDED").map { InboundVietnamese.status(it) })
        val list=box();body.addView(list)
        fun render() {
            list.removeAllViews()
            val q=query.text.toString().trim()
            val filtered=suppliers.filter { (status.selectedItemPosition==0 || it.status==listOf("","ACTIVE","SUSPENDED")[status.selectedItemPosition]) &&
                listOf(it.id,it.name,it.tax,it.phone).any { v -> v.contains(q,true) } }
            filtered.forEach { s ->
                val c=card(list,s.name,s.id+" • "+InboundVietnamese.status(s.status)+"\nMã số thuế: "+s.tax+"\n"+
                    "Phải trả: "+InboundRules.amount(debts[s.id] ?: 0)+"\n"+s.bank+" • "+s.account+"\nChủ tài khoản: "+s.holder)
                button(c,"Hồ sơ và Sổ công nợ") { supplierDetail(s,debts[s.id] ?: 0) }
            }
            if(filtered.isEmpty()) text(list,"Chưa có nhà cung cấp phù hợp. Kế toán hoặc Chủ cửa hàng có quyền thêm nhà cung cấp.")
        }
        query.addTextChangedListener { render() };status.onItemSelectedListener=selection { render() };render()
    }
    private fun selection(action: ()->Unit)=object: AdapterView.OnItemSelectedListener {
        override fun onItemSelected(p: AdapterView<*>?,v: View?,pos: Int,id: Long)=action()
        override fun onNothingSelected(p: AdapterView<*>?) {}
    }
    private fun supplierEditor(s: Supplier?) {
        val f=box();val id=input(f,"Mã nhà cung cấp",s?.id ?: "").apply { isEnabled=s==null }
        val name=input(f,"Tên pháp nhân",s?.name ?: "")
        val tax=input(f,"Mã số thuế (hỗ trợ nhà cung cấp quốc tế)",s?.tax ?: "")
        val contact=input(f,"Người liên hệ",s?.contact ?: "")
        val phone=input(f,"Điện thoại",s?.phone ?: "")
        val email=input(f,"Thư điện tử",s?.email ?: "")
        val address=input(f,"Địa chỉ",s?.address ?: "",true)
        val bank=input(f,"Ngân hàng / chi nhánh",s?.bank ?: "")
        val account=input(f,"Số tài khoản ngân hàng quốc tế",s?.account ?: "")
        val holder=input(f,"Chủ tài khoản theo pháp nhân",s?.holder ?: "")
        dialog(if(s==null) "Thêm nhà cung cấp" else "Sửa hồ sơ nhà cung cấp",f) {
            repo.saveSupplier(user!!,Supplier(id.text.toString().trim().uppercase(),name.text.toString().trim(),
                tax.text.toString().trim(),contact.text.toString().trim(),phone.text.toString().trim(),email.text.toString().trim(),
                address.text.toString().trim(),bank.text.toString().trim(),account.text.toString().trim().replace(" ",""),
                holder.text.toString().trim(),s?.status ?: "ACTIVE"));home()
        }
    }
    private fun supplierDetail(s: Supplier,balance: Long) {
        page(s.name,s.id+" • "+InboundVietnamese.status(s.status))
        text(body,"Mã số thuế: "+s.tax+"\nLiên hệ: "+s.contact+"\n"+s.phone+" • "+s.email+"\n"+s.address)
        text(body,s.bank+"\n"+s.account+"\nChủ tài khoản: "+s.holder)
        text(body,if(balance>=0) "Còn phải trả: "+InboundRules.amount(balance) else "Nhà cung cấp cần hoàn / đối soát: "+InboundRules.amount(-balance),20f,blue)
        if(InboundRules.allowed(user!!.role,"SUPPLIER")) button(body,"Sửa hồ sơ và ngân hàng") { supplierEditor(s) }
        if(InboundRules.allowed(user!!.role,"STATUS")) button(body,if(s.status=="ACTIVE") "Tạm ngừng hợp tác" else "Mở lại hợp tác") {
            reason("Thay đổi trạng thái nhà cung cấp") { repo.toggleSupplier(user!!,s.id,it);home() }
        }
        val from=input(body,"Từ ngày (ngày/tháng/năm, để trống = tất cả)")
        val to=input(body,"Đến ngày (ngày/tháng/năm, để trống = tất cả)")
        button(body,"Xem sổ công nợ theo kỳ") { task {
            val lo=from.text.toString().trim().takeIf { it.isNotEmpty() }?.let { LocalDate.parse(it,day) }
            val hi=to.text.toString().trim().takeIf { it.isNotEmpty() }?.let { LocalDate.parse(it,day) }
            require(lo==null || hi==null || !lo.isAfter(hi)) { "Khoảng ngày không hợp lệ." }
            val ledger=repo.ledger(s.id)
            val opening=ledger.filter { lo!=null && LocalDate.parse(it[0].take(10),day).isBefore(lo) }.sumOf { it[3].toLong() }
            val rows=ledger.filter { val d=LocalDate.parse(it[0].take(10),day);(lo==null || !d.isBefore(lo)) && (hi==null || !d.isAfter(hi)) }
            val content="Đầu kỳ: "+InboundRules.amount(opening)+"\n\n"+rows.joinToString("\n\n") {
                it[0]+" • "+InboundVietnamese.kind(it[1])+"\n"+it[2]+" • "+InboundRules.amount(it[3].toLong())+"\n"+it[4]
            }+"\n\nCuối kỳ: "+InboundRules.amount(Math.addExact(opening,rows.sumOf { it[3].toLong() }))
            val f=box();text(f,content)
            button(f,"In / Lưu PDF") { InboundPrinter.print(this,s.name,"Sổ công nợ",content) }
            dialog("Sổ công nợ",f,"Đóng") {}
        } }
        button(body,"Quay lại") { home() }
    }
    private fun receiptsScreen(receipts: List<Receipt>,suppliers: List<Supplier>) {
        if(InboundRules.allowed(user!!.role,"DRAFT")) button(body,"+ Tạo phiếu nhập") { task {
            require(suppliers.any { it.status=="ACTIVE" }) { "Cần kế toán tạo nhà cung cấp đang hợp tác trước." }
            receiptEditor(Receipt(repo.code("PN"),suppliers.first { it.status=="ACTIVE" }.id,"",LocalDate.now().format(day),
                "",0,0,0,0,0,0,0,emptyList()))
        } }
        val q=input(body,"Tìm mã phiếu / hóa đơn / nhà cung cấp")
        val status=pick(body,"Trạng thái phiếu",listOf("Tất cả","DRAFT","APPROVED","CANCELLED").map { InboundVietnamese.status(it) })
        val list=box();body.addView(list)
        fun render() {
            list.removeAllViews()
            val filtered=receipts.filter { r -> (status.selectedItemPosition==0 || r.status==listOf("","DRAFT","APPROVED","CANCELLED")[status.selectedItemPosition]) &&
                (r.id+" "+r.invoice+" "+suppliers.find { it.id==r.supplier }?.name).contains(q.text.toString().trim(),true) }
            filtered.forEach { r ->
                val t=InboundRules.totals(r)
                val c=card(list,r.id+" • "+label(r.status),r.invoice+" • "+r.date+"\n"+
                    (suppliers.find { it.id==r.supplier }?.name ?: r.supplier)+"\n"+t.pieces+" chiếc • "+InboundRules.amount(t.assets))
                button(c,"Xem phiếu") { receiptDetail(r) }
            }
            if(filtered.isEmpty()) text(list,"Chưa có phiếu nhập phù hợp.")
        }
        q.addTextChangedListener { render() };status.onItemSelectedListener=selection { render() };render()
    }
    private fun label(status: String)=InboundVietnamese.status(status)
    private fun receiptText(r: Receipt): String {
        val t=InboundRules.totals(r)
        val costs=runCatching { InboundRules.costs(r) }.getOrDefault(emptyMap())
        return "Phiếu: "+r.id+"\nNhà cung cấp: "+r.supplier+"\nHóa đơn: "+r.invoice+"\nNgày nhận: "+r.date+"\nTrạng thái: "+label(r.status)+
            "\nNgười lập: "+userLabel(r.creator)+"\nKế toán đối soát: "+userLabel(r.checkedBy)+" • "+r.checkedAt+
            "\nNgười duyệt: "+userLabel(r.approver)+" • "+r.approvedAt+"\n\n"+
            r.lines.joinToString("\n\n") { l ->
                l.sku+" — "+l.name+"\n"+l.boxes+" thùng × "+l.factor+" + "+l.loose+" lẻ = "+l.quantity+
                    " chiếc\nGiá mua/chiếc: "+InboundRules.amount(l.price)+"\nKệ: "+l.bin+"\n"+
                    l.serials.joinToString("\n") { s -> s+(costs[s]?.let { " • Giá vốn: "+InboundRules.amount(it) } ?: "") }
            }+"\n\nTiền hàng: "+InboundRules.amount(t.goods)+"\nChiết khấu: "+InboundRules.amount(r.discount)+
            "\nThuế giá trị gia tăng (không cộng vào giá vốn): "+InboundRules.amount(r.vat)+
            "\nVận chuyển: "+InboundRules.amount(r.shipping)+"\nThuế nhập khẩu: "+InboundRules.amount(r.customs)+
            "\nBảo hiểm: "+InboundRules.amount(r.insurance)+"\nPhí khác: "+InboundRules.amount(r.other)+
            "\nPhí trong đó phải trả Nhà cung cấp: "+InboundRules.amount(r.supplierFees)+
            "\nTổng giá vốn: "+InboundRules.amount(t.assets)+"\nPhải trả Nhà cung cấp: "+InboundRules.amount(t.payable)+"\nGhi chú: "+r.note
    }
    private fun receiptDetail(r: Receipt) {
        page(r.id,label(r.status)+" • "+r.invoice)
        text(body,receiptText(r))
        if(r.status=="DRAFT") {
            if(r.creator==user!!.userId || user!!.role in setOf("ACCOUNTANT","STORE_OWNER"))
                button(body,"Sửa / Quét tiếp số sê-ri") { task { receiptEditor(r) } }
            if(InboundRules.allowed(user!!.role,"PAYMENT")) button(body,"Đối soát hóa đơn và chi phí") {
                confirm("Đối soát phiếu nhập","Xác nhận đã kiểm tra hóa đơn, phân bổ chi phí và số lượng số sê-ri?") { repo.checkReceipt(user!!,r.id);home() }
            }
            if(InboundRules.allowed(user!!.role,"RECEIVE")) button(body,"Duyệt và Chốt nhập kho") {
                confirm("Chốt nhập kho","Xác nhận đã kiểm đếm vật lý, kiểm tra vị trí kệ và chứng từ kế toán? Tồn kho và công nợ sẽ được ghi nhận.") {
                    repo.approveReceipt(user!!,r.id,true);home()
                }
            }
            if(r.creator==user!!.userId || user!!.role in setOf("WAREHOUSE_MANAGER","STORE_OWNER"))
                button(body,"Hủy phiếu nháp") { reason("Hủy phiếu nhập") { repo.cancelReceipt(user!!,r.id,it);home() } }
        }
        if(r.status=="APPROVED") button(body,"In A4 / Lưu PDF") { InboundPrinter.print(this,r.id,"PHIẾU NHẬP KHO",receiptText(r)) }
        button(body,"Quay lại") { home() }
    }
    private suspend fun receiptEditor(r: Receipt) {
        val suppliers=repo.suppliers()
        val products=withContext(Dispatchers.IO) { repo.db.productDao().getAllProducts().filter { it.status!="DISCONTINUED" } }
        editing=r
        page("Lập phiếu nhập",r.id+" • Số tiền nhập bằng đồng, không phân cách hàng nghìn")
        val choices=suppliers.filter { it.status=="ACTIVE" || it.id==r.supplier }
        val supplier=pick(body,"Nhà cung cấp",choices.map { it.id+" • "+it.name },choices.indexOfFirst { it.id==r.supplier }.coerceAtLeast(0))
        val invoice=input(body,"Số hóa đơn *",r.invoice)
        val date=input(body,"Ngày nhận (ngày/tháng/năm) *",r.date)
        val note=input(body,"Ghi chú / chứng từ vận chuyển",r.note,true)
        text(body,"HÀNG HÓA và SỐ SÊ-RI",17f,blue)
        val lines=r.lines.toMutableList()
        val linePanel=box();body.addView(linePanel)
        val shipping=input(body,"Vận chuyển",InboundRules.input(r.shipping),number=true)
        val customs=input(body,"Thuế nhập khẩu",InboundRules.input(r.customs),number=true)
        val insurance=input(body,"Bảo hiểm",InboundRules.input(r.insurance),number=true)
        val other=input(body,"Chi phí nhập hàng khác",InboundRules.input(r.other),number=true)
        val discount=input(body,"Chiết khấu tiền hàng",InboundRules.input(r.discount),number=true)
        val vat=input(body,"giá trị gia tăng đầu vào được khấu trừ (không vốn hóa)",InboundRules.input(r.vat),number=true)
        val owedFees=input(body,"Trong tổng phí trên, phần phải trả chính nhà cung cấp",InboundRules.input(r.supplierFees),number=true)
        text(body,"Phí trả vận chuyển và giao nhận/hải quan riêng vẫn vào giá vốn, không tự cộng vào nợ nhà cung cấp.",13f,muted)
        fun collect()=r.copy(supplier=choices[supplier.selectedItemPosition].id,invoice=invoice.text.toString().trim(),
            date=date.text.toString().trim(),note=note.text.toString().trim(),lines=lines.toList(),
            shipping=InboundRules.money(shipping.text.toString()),customs=InboundRules.money(customs.text.toString()),
            insurance=InboundRules.money(insurance.text.toString()),other=InboundRules.money(other.text.toString()),
            discount=InboundRules.money(discount.text.toString()),vat=InboundRules.money(vat.text.toString()),
            supplierFees=InboundRules.money(owedFees.text.toString()))
        captureDraft={ collect() }
        fun renderLines() {
            linePanel.removeAllViews()
            lines.forEachIndexed { index,l ->
                val c=card(linePanel,l.sku,l.quantity.toString()+" chiếc • số sê-ri "+l.serials.size+"/"+l.quantity+"\nKệ: "+l.bin)
                button(c,"Sửa dòng / Quét số sê-ri") { lineEditor(l,products) { next -> lines[index]=next;renderLines() } }
                button(c,"Bỏ dòng hàng") { lines.removeAt(index);renderLines() }
            }
        }
        renderLines()
        button(body,"+ Thêm mã sản phẩm") { lineEditor(null,products) { l ->
            require(lines.none { it.sku==l.sku }) { "mã sản phẩm đã có trong phiếu; sửa dòng hiện có." }
            lines.add(l);renderLines()
        } }
        button(body,"Tính tổng và Kiểm tra giá vốn") { task {
            val draft=collect();val t=InboundRules.totals(draft);val cost=InboundRules.costs(draft)
            message(t.pieces.toString()+" chiếc\nGiá vốn: "+InboundRules.amount(t.assets)+"\nPhải trả Nhà cung cấp: "+InboundRules.amount(t.payable)+
                "\n\n"+cost.entries.joinToString("\n") { it.key+": "+InboundRules.amount(it.value) })
        } }
        button(body,"Lưu phiếu nháp") { task { val saved=repo.saveReceipt(user!!,collect());editing=null;captureDraft=null;receiptDetail(saved) } }
        button(body,"Quay lại danh sách") {
            confirm("Rời phiếu nhập?","Các thay đổi chưa bấm Lưu nháp sẽ không được ghi nhận.") { editing=null;captureDraft=null;home() }
        }
    }
    private fun lineEditor(old: InboundLine?,products: List<ProductEntity>,done: (InboundLine)->Unit) {
        if(products.isEmpty()) return message("Chưa có mã sản phẩm. Cần thành viên 1 bổ sung danh mục sản phẩm.")
        val f=box()
        val sku=pick(f,"mã sản phẩm",products.map { it.productCode+" • "+it.name },products.indexOfFirst { it.productCode==old?.sku }.coerceAtLeast(0))
        sku.isEnabled=old==null
        val factor=text(f,"Hệ số quy đổi: "+products[sku.selectedItemPosition].conversionRate+" chiếc/thùng")
        val boxes=input(f,"Số thùng",old?.boxes?.toString() ?: "0",number=true)
        val loose=input(f,"Số chiếc lẻ",old?.loose?.toString() ?: "1",number=true)
        val price=input(f,"Giá mua 1 chiếc (đồng)",old?.price?.let { InboundRules.input(it) } ?: "",number=true)
        val bin=input(f,"Vị trí kệ nhận hàng *",old?.bin ?: "")
        val serial=input(f,"số sê-ri: mỗi mã một dòng, hoặc phân cách bằng dấu phẩy",old?.serials?.joinToString("\n") ?: "",true)
        serial.inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        val count=text(f,"")
        fun quantity()=InboundRules.quantity(boxes.text.toString().toInt(),products[sku.selectedItemPosition].conversionRate,loose.text.toString().toInt())
        fun update() {
            count.text=runCatching { "Đã quét "+InboundRules.serials(serial.text.toString()).size+" / "+quantity()+" chiếc" }.getOrDefault("Nhập số lượng nguyên hợp lệ.")
        }
        sku.onItemSelectedListener=selection { factor.text="Hệ số quy đổi: "+products[sku.selectedItemPosition].conversionRate+" chiếc/thùng";update() }
        boxes.addTextChangedListener { update() };loose.addTextChangedListener { update() };serial.addTextChangedListener { update() };update()
        button(f,"Quét mã bằng máy ảnh") {
            val scanner=GmsBarcodeScanning.getClient(this)
            scanner.startScan().addOnSuccessListener { barcode ->
                val code=barcode.rawValue?.let { InboundRules.serials(it) } ?: emptyList()
                task {
                    require(code.size==1) { "Mã quét không chứa một số sê-ri hợp lệ." }
                    val current=InboundRules.serials(serial.text.toString())
                    require(current.size<quantity()) { "Đã đủ số lượng số sê-ri của dòng hàng." }
                    require(code[0] !in current && repo.serialAvailable(code[0])) { "số sê-ri bị trùng: "+code[0] }
                    serial.setText((current+code[0]).joinToString("\n"))
                    android.media.ToneGenerator(android.media.AudioManager.STREAM_NOTIFICATION,60).let {
                        it.startTone(android.media.ToneGenerator.TONE_PROP_ACK,100)
                        android.os.Handler(mainLooper).postDelayed({ it.release() },200)
                    }
                }
            }.addOnFailureListener { message("Chưa quét được mã. Bạn có thể nhập hoặc dán số sê-ri. Hãy kiểm tra Dịch vụ Google Play và bộ phận quét mã vạch trên thiết bị.") }
        }
        button(f,"Chuẩn bị bộ phận quét Google") {
            ModuleInstall.getClient(this).installModules(com.google.android.gms.common.moduleinstall.ModuleInstallRequest.newBuilder()
                .addApi(GmsBarcodeScanning.getClient(this)).build())
                .addOnSuccessListener { Toast.makeText(this,"Đã yêu cầu bộ phận quét; thử lại nút máy ảnh.",Toast.LENGTH_LONG).show() }
                .addOnFailureListener { message("Chưa tải được bộ phận quét mã. Vui lòng kiểm tra kết nối mạng và thử lại.") }
        }
        dialog("Dòng hàng nhập kho",f) {
            val p=products[sku.selectedItemPosition];val qty=quantity();val codes=InboundRules.serials(serial.text.toString())
            require(qty in 1..10000 && codes.size<=qty && codes.distinct().size==codes.size) { "Số lượng phải hợp lệ, số sê-ri không trùng và không vượt số chiếc." }
            val buy=InboundRules.money(price.text.toString())
            require(buy>0 && bin.text.isNotBlank()) { "Cần giá mua và vị trí kệ." }
            for(s in codes) require(repo.serialAvailable(s)) { "số sê-ri đã có trong hệ thống: $s" }
            done(InboundLine(p.productCode,p.name,boxes.text.toString().toInt(),loose.text.toString().toInt(),p.conversionRate,buy,
                bin.text.toString().trim(),codes))
        }
    }
    private fun paymentsScreen(payments: List<Voucher>,suppliers: List<Supplier>) {
        if(InboundRules.allowed(user!!.role,"PAYMENT")) button(body,"+ Lập phiếu chi nhà cung cấp") {
            if(suppliers.isEmpty()) message("Chưa có nhà cung cấp.") else {
                val f=box();val s=pick(f,"Nhà cung cấp",suppliers.map { it.id+" • "+it.name })
                val amount=input(f,"Số tiền thanh toán (đồng)",number=true)
                val method=pick(f,"Phương thức",listOf("Chuyển khoản","Tiền mặt"))
                val ref=input(f,"Mã giao dịch / số phiếu tiền mặt *")
                val note=input(f,"Nội dung và hóa đơn liên quan *",multiline=true)
                text(f,"Trên 50 triệu đồng cần Chủ cửa hàng duyệt. Phiếu nháp chưa giảm công nợ.")
                dialog("Lập phiếu chi",f) { repo.createPayment(user!!,suppliers[s.selectedItemPosition].id,
                    InboundRules.money(amount.text.toString()),if(method.selectedItemPosition==0) "TRANSFER" else "CASH",
                    ref.text.toString(),note.text.toString());home() }
            }
        }
        payments.forEach { p ->
            val detail="Nhà cung cấp: "+p.supplier+"\n"+InboundRules.amount(p.amount)+" • "+InboundVietnamese.method(p.method)+"\nTham chiếu: "+p.reference+
                "\n"+p.note+"\nNgười lập: "+userLabel(p.creator)+"\nNgười duyệt: "+userLabel(p.approver)+"\n"+p.date
            val c=card(title=p.id+" • "+label(p.status),detail=detail)
            if(p.status=="DRAFT" && InboundRules.allowed(user!!.role,"PAYMENT")) {
                button(c,"Duyệt và Ghi nhận chi") { confirm("Ghi nhận phiếu chi","Xác nhận đã kiểm tra chứng từ, tài khoản thụ hưởng và số tiền thực chi?") { repo.postPayment(user!!,p.id);home() } }
                button(c,"Hủy phiếu chi nháp") { reason("Hủy phiếu chi") { repo.cancelVoucher(user!!,p.id,"PAYMENT",it);home() } }
            }
            if(p.status=="POSTED") button(c,"In phiếu chi / PDF") { InboundPrinter.print(this,p.id,"PHIẾU CHI nhà cung cấp",detail) }
        }
        if(payments.isEmpty()) text(body,"Chưa có phiếu chi.")
    }
    private fun returnsScreen(returns: List<SupplierReturn>,suppliers: List<Supplier>) {
        if(InboundRules.allowed(user!!.role,"DRAFT")) button(body,"+ Lập phiếu trả nhà cung cấp") {
            if(suppliers.isEmpty()) message("Chưa có nhà cung cấp.") else {
                val f=box();val s=pick(f,"Nhà cung cấp",suppliers.map { it.id+" • "+it.name })
                val serial=input(f,"số sê-ri lỗi (mỗi mã một dòng)",multiline=true)
                val reason=input(f,"Nguyên nhân lỗi *",multiline=true)
                val evidence=input(f,"Số biên bản / chứng từ giảm công nợ được nhà cung cấp chấp thuận *")
                val credit=input(f,"Số tiền nhà cung cấp chấp thuận hoàn / khấu trừ (đồng)",number=true)
                text(f,"số sê-ri phải thuộc phiếu nhập thành viên 2 gốc của nhà cung cấp và đang ở kho lỗi. Chủ cửa hàng duyệt sau đối chiếu thủ kho/kế toán.")
                dialog("Lập phiếu trả hàng",f) {
                    repo.createReturn(user!!,suppliers[s.selectedItemPosition].id,InboundRules.serials(serial.text.toString()),
                        reason.text.toString().trim(),evidence.text.toString().trim(),InboundRules.money(credit.text.toString()));home()
                }
            }
        }
        returns.forEach { r ->
            val detail="Nhà cung cấp: "+r.supplier+"\nSố sê-ri:\n"+r.serials.joinToString("\n")+"\nLý do: "+r.reason+
                "\nChứng từ Nhà cung cấp: "+r.evidence+"\nHoàn / khấu trừ: "+InboundRules.amount(r.credit)+
                "\nNgười lập: "+userLabel(r.creator)+"\nNgười duyệt: "+userLabel(r.approver)+"\n"+r.date
            val c=card(title=r.id+" • "+label(r.status),detail=detail)
            if(r.status=="DRAFT") {
                if(InboundRules.allowed(user!!.role,"RETURN_APPROVE"))
                    button(c,"Duyệt trả hàng nhà cung cấp") { confirm("Duyệt xuất trả","Xác nhận thủ kho đã kiểm đếm, kế toán đối chiếu chứng từ giảm công nợ và nhà cung cấp chấp thuận số tiền?") { repo.approveReturn(user!!,r.id,true);home() } }
                button(c,"Hủy phiếu trả nháp") { reason("Hủy phiếu trả") { repo.cancelVoucher(user!!,r.id,"RETURN",it);home() } }
            }
            if(r.status=="APPROVED") button(c,"In phiếu trả / PDF") { InboundPrinter.print(this,r.id,"PHIẾU TRẢ nhà cung cấp",detail) }
        }
        if(returns.isEmpty()) text(body,"Chưa có phiếu trả nhà cung cấp.")
    }
    private fun sync() {
        val f=box()
        val prefs=getSharedPreferences("outbound_sync",MODE_PRIVATE)
        val url=input(f,"Máy chủ sự kiện (http://IP:8080 hoặc HTTPS)",prefs.getString("url","") ?: "")
        val token=input(f,"Mã xác thực do máy chủ cấp",prefs.getString("token","") ?: "").apply {
            inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        text(f,"Gửi hàng đợi nhật ký chung. Máy chủ nhận sự kiện; dữ liệu tồn kho vẫn được xử lý tại thiết bị. Không dùng để duyệt kho đồng thời giữa nhiều máy.")
        dialog("Đồng bộ sự kiện",f,"Gửi dữ liệu") {
            prefs.edit().putString("url",url.text.toString().trim()).putString("token",token.text.toString().trim()).apply()
            val dao=repo.db.outboundWorkflowDao()
            val queue=object: OutboundSyncQueue {
                override suspend fun pending()=dao.pendingEvents()
                override suspend fun acknowledge(eventId: String,timestamp: String)=dao.markSynced(eventId,timestamp)
                override suspend fun fail(eventId: String,message: String)=dao.markFailed(eventId,message)
                override suspend fun count()=dao.pendingCount()
            }
            val result=OutboundNetworkClient.syncPending(queue,OutboundSyncConfig(url.text.toString(),token.text.toString()))
            message("Đã gửi: "+result.sent+"\nCòn chờ: "+result.pending+"\n"+(result.error?.let { InboundVietnamese.syncError(it) } ?: "Máy chủ đã xác nhận dữ liệu."))
        }
    }
}
