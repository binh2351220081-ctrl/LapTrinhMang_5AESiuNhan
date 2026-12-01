package com.example.chronovaultwms.inbound.tv2

import android.content.ContentValues
import androidx.room.withTransaction
import com.example.chronovaultwms.core.database.*
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID

/** Extension tables share the existing Room connection and transaction without altering v6. */
class InboundRepository(val db: ChronoVaultDatabase) {
    private val gson = Gson()
    private val sql get() = db.openHelper.writableDatabase
    fun now(): String = LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss"))
    fun code(prefix: String) = prefix + "-" + UUID.randomUUID().toString().take(12).uppercase()
    private fun cv(vararg pairs: Pair<String,Any?>) = ContentValues().apply {
        pairs.forEach { (k,v) -> when(v) {
            null -> putNull(k); is Long -> put(k,v); is Int -> put(k,v); else -> put(k,v.toString())
        } }
    }
    private fun rows(query: String, vararg args: Any): List<List<String>> =
        sql.query(query,args).use { c -> buildList {
            while(c.moveToNext()) add((0 until c.columnCount).map { if(c.isNull(it)) "" else c.getString(it) })
        } }
    suspend fun initialize() = withContext(Dispatchers.IO) {
        db.withTransaction {
            sql.execSQL("CREATE TABLE IF NOT EXISTS tv2_suppliers (id TEXT PRIMARY KEY NOT NULL, name TEXT NOT NULL, tax TEXT NOT NULL COLLATE NOCASE UNIQUE, status TEXT NOT NULL, data TEXT NOT NULL)")
            sql.execSQL("CREATE TABLE IF NOT EXISTS tv2_documents (id TEXT PRIMARY KEY NOT NULL, type TEXT NOT NULL, supplier TEXT NOT NULL, status TEXT NOT NULL, revision INTEGER NOT NULL DEFAULT 0, data TEXT NOT NULL)")
            sql.execSQL("CREATE TABLE IF NOT EXISTS tv2_invoices (supplier TEXT NOT NULL, invoice TEXT NOT NULL COLLATE NOCASE, receipt TEXT NOT NULL UNIQUE, PRIMARY KEY(supplier,invoice))")
            sql.execSQL("CREATE TABLE IF NOT EXISTS tv2_origins (serial TEXT PRIMARY KEY NOT NULL COLLATE NOCASE, receipt TEXT NOT NULL, supplier TEXT NOT NULL)")
            sql.execSQL("CREATE TABLE IF NOT EXISTS tv2_ledger (entry TEXT PRIMARY KEY NOT NULL, supplier TEXT NOT NULL, reference TEXT NOT NULL UNIQUE, kind TEXT NOT NULL, amount INTEGER NOT NULL, at TEXT NOT NULL, actor TEXT NOT NULL)")
            sql.execSQL("CREATE TABLE IF NOT EXISTS tv2_returned (serial TEXT PRIMARY KEY NOT NULL COLLATE NOCASE, voucher TEXT NOT NULL)")
            sql.execSQL("CREATE INDEX IF NOT EXISTS tv2_doc_supplier ON tv2_documents(supplier,type,status)")
        }
    }
    suspend fun login(username: String, password: String): UserEntity = withContext(Dispatchers.IO) {
        val u = db.userDao().login(username.trim(),password)
        require(u != null && u.status == "ACTIVE") { "Sai tài khoản, mật khẩu hoặc tài khoản đã bị khóa." }
        u
    }
    private suspend fun <T> change(u: UserEntity, action: String, block: suspend (UserEntity)->T): T =
        withContext(Dispatchers.IO) { db.withTransaction {
            val actual=db.userDao().getUserById(u.userId)
            require(actual != null && actual.status=="ACTIVE" && actual.role==u.role) { "Phiên làm việc không còn hợp lệ. Đăng nhập lại." }
            require(InboundRules.allowed(actual.role,action)) { "Vai trò hiện tại không có quyền thực hiện thao tác này." }
            block(actual)
        } }
    private fun <T> document(id: String, type: String, clazz: Class<T>): T? =
        rows("SELECT data FROM tv2_documents WHERE id=? AND type=?",id,type).firstOrNull()?.let { gson.fromJson(it[0],clazz) }
    private fun put(id: String, type: String, supplier: String, status: String, data: Any, revision: Int = 0) {
        val v=cv("id" to id,"type" to type,"supplier" to supplier,"status" to status,"revision" to revision,"data" to gson.toJson(data))
        if(rows("SELECT id FROM tv2_documents WHERE id=?",id).isEmpty()) sql.insert("tv2_documents",0,v)
        else sql.update("tv2_documents",0,v,"id=?",arrayOf(id))
    }
    private fun supplier(id: String): Supplier = rows("SELECT data FROM tv2_suppliers WHERE id=?",id)
        .firstOrNull()?.let { gson.fromJson(it[0],Supplier::class.java) } ?: error("Không tìm thấy nhà cung cấp.")
    private fun balance(id: String) = rows("SELECT COALESCE(SUM(amount),0) FROM tv2_ledger WHERE supplier=?",id)[0][0].toLong()
    private fun entry(id: String, ref: String, kind: String, amount: Long, u: UserEntity) {
        sql.insert("tv2_ledger",0,cv("entry" to code("LED"),"supplier" to id,"reference" to ref,
            "kind" to kind,"amount" to amount,"at" to now(),"actor" to u.fullName))
    }
    private suspend fun audit(u: UserEntity, action: String, ref: String, details: String) {
        db.auditLogDao().insert(AuditLogEntity(timestamp=now(),actorName=u.fullName,role=u.role,
            action="TV2_$action",details=ref+" — "+details,ipAddress="Thiết bị Android"))
    }
    private suspend fun event(type: String, id: String, payload: Any) {
        db.outboundWorkflowDao().insertSyncEvent(OutboundSyncEventEntity(code("EVT"),type,id,gson.toJson(payload),now()))
    }
    suspend fun suppliers(): List<Supplier> = withContext(Dispatchers.IO) {
        rows("SELECT data FROM tv2_suppliers ORDER BY name COLLATE NOCASE").map { gson.fromJson(it[0],Supplier::class.java) }
    }
    suspend fun balances(): Map<String,Long> = withContext(Dispatchers.IO) {
        rows("SELECT supplier,SUM(amount) FROM tv2_ledger GROUP BY supplier").associate { it[0] to it[1].toLong() }
    }
    suspend fun ledger(id: String): List<List<String>> = withContext(Dispatchers.IO) {
        rows("SELECT at,kind,reference,amount,actor FROM tv2_ledger WHERE supplier=? ORDER BY rowid",id)
    }
    suspend fun receipts(): List<Receipt> = withContext(Dispatchers.IO) {
        rows("SELECT data FROM tv2_documents WHERE type='RECEIPT' ORDER BY rowid DESC").map { gson.fromJson(it[0],Receipt::class.java) }
    }
    suspend fun payments(): List<Voucher> = withContext(Dispatchers.IO) {
        rows("SELECT data FROM tv2_documents WHERE type='PAYMENT' ORDER BY rowid DESC").map { gson.fromJson(it[0],Voucher::class.java) }
    }
    suspend fun returns(): List<SupplierReturn> = withContext(Dispatchers.IO) {
        rows("SELECT data FROM tv2_documents WHERE type='RETURN' ORDER BY rowid DESC").map { gson.fromJson(it[0],SupplierReturn::class.java) }
    }
    suspend fun saveSupplier(u: UserEntity, s: Supplier) = change(u,"SUPPLIER") { actor ->
        require(s.id.matches(Regex("[A-Za-z0-9_-]{3,50}"))) { "Mã nhà cung cấp gồm 3–50 ký tự chữ, số, dấu - hoặc _." }
        require(s.name.isNotBlank() && s.tax.isNotBlank()) { "Tên nhà cung cấp và mã số thuế không được trống." }
        require(s.tax.matches(Regex("[A-Za-z0-9.\\-]{5,30}"))) { "mã số thuế không hợp lệ (hỗ trợ nhà cung cấp quốc tế)." }
        require(s.phone.isBlank() || s.phone.matches(Regex("[+0-9 ()\\-]{6,25}"))) { "Số điện thoại không hợp lệ." }
        require(s.email.isBlank() || android.util.Patterns.EMAIL_ADDRESS.matcher(s.email).matches()) { "Thư điện tử không hợp lệ." }
        require(s.account.matches(Regex("[A-Za-z0-9]{6,34}")) && s.bank.isNotBlank() && s.holder.isNotBlank()) { "Cần ngân hàng, chủ tài khoản và số tài khoản 6–34 ký tự." }
        val old=rows("SELECT data FROM tv2_suppliers WHERE id=?",s.id).firstOrNull()?.let { gson.fromJson(it[0],Supplier::class.java) }
        require(s.status == (old?.status ?: "ACTIVE")) { "Đổi trạng thái nhà cung cấp qua chức năng riêng của Chủ cửa hàng." }
        require(rows("SELECT id FROM tv2_suppliers WHERE tax=? COLLATE NOCASE AND id<>?",s.tax,s.id).isEmpty()) { "Mã số thuế đã được dùng bởi nhà cung cấp khác." }
        val v=cv("id" to s.id,"name" to s.name,"tax" to s.tax,"status" to s.status,"data" to gson.toJson(s))
        if(old==null) sql.insert("tv2_suppliers",0,v) else sql.update("tv2_suppliers",0,v,"id=?",arrayOf(s.id))
        audit(actor,"SUPPLIER",s.id,"Cập nhật hồ sơ và tài khoản thụ hưởng"); event("SUPPLIER_UPDATED",s.id,s)
    }
    suspend fun toggleSupplier(u: UserEntity, id: String, reason: String) = change(u,"STATUS") { actor ->
        require(reason.isNotBlank()) { "Cần lý do thay đổi hợp tác." }
        val s=supplier(id).let { it.copy(status=if(it.status=="ACTIVE") "SUSPENDED" else "ACTIVE") }
        sql.update("tv2_suppliers",0,cv("status" to s.status,"data" to gson.toJson(s)),"id=?",arrayOf(id))
        audit(actor,"SUPPLIER_STATUS",id,InboundVietnamese.status(s.status)+": "+reason); event("SUPPLIER_UPDATED",id,s)
    }
    private suspend fun validate(r: Receipt, complete: Boolean) {
        require(supplier(r.supplier).status=="ACTIVE") { "nhà cung cấp đã ngừng hợp tác." }
        require(r.invoice.isNotBlank() && r.date.isNotBlank()) { "Cần số hóa đơn và ngày nhận." }
        java.time.LocalDate.parse(r.date,DateTimeFormatter.ofPattern("dd/MM/uuuu").withResolverStyle(java.time.format.ResolverStyle.STRICT))
        val all=r.lines.flatMap { it.serials }
        require(all.distinct().size==all.size) { "Có số sê-ri trùng giữa các dòng mã sản phẩm." }
        require(r.lines.map { it.sku }.distinct().size==r.lines.size) { "Mỗi mã sản phẩm chỉ xuất hiện một dòng." }
        InboundRules.totals(r)
        r.lines.forEach { l ->
            val p=db.productDao().getProductByCode(l.sku)
            require(p!=null && p.status!="DISCONTINUED") { "mã sản phẩm không tồn tại hoặc ngừng bán: "+l.sku }
            require(l.factor==p.conversionRate) { "Hệ số mã sản phẩm đã thay đổi. Mở lại dòng hàng để cập nhật." }
            require(l.quantity in 1..10000 && l.price>0 && l.bin.isNotBlank()) { "Cần số lượng 1–10.000, giá mua và vị trí kệ." }
            require(l.serials.size<=l.quantity) { "Thừa số sê-ri: "+l.sku }
            l.serials.forEach { s ->
                require(s==s.trim().uppercase(java.util.Locale.ROOT) && s.matches(Regex("[A-Z0-9._/\\-]{1,100}"))) { "số sê-ri không hợp lệ: $s" }
                require(rows("SELECT serialNumber FROM serials WHERE UPPER(TRIM(serialNumber))=?",s).isEmpty()) { "số sê-ri đã có trong hệ thống: $s" }
            }
            if(complete) require(l.serials.size==l.quantity) { "Thiếu số sê-ri: "+l.sku+" ("+l.serials.size+"/"+l.quantity+")." }
        }
        if(complete) InboundRules.costs(r)
    }
    suspend fun serialAvailable(s: String): Boolean = withContext(Dispatchers.IO) {
        rows("SELECT serialNumber FROM serials WHERE UPPER(TRIM(serialNumber))=?",s.trim().uppercase(java.util.Locale.ROOT)).isEmpty()
    }
    suspend fun saveReceipt(u: UserEntity, r: Receipt): Receipt = change(u,"DRAFT") { actor ->
        val old=document(r.id,"RECEIPT",Receipt::class.java)
        require(old==null || (old.status=="DRAFT" && old.revision==r.revision)) { "Phiếu đã thay đổi hoặc đã khóa. Mở lại phiếu." }
        require(old==null || old.creator==actor.userId || actor.role in setOf("ACCOUNTANT","STORE_OWNER")) { "Chỉ sửa phiếu nháp do mình lập." }
        validate(r,false)
        require(rows("SELECT receipt FROM tv2_invoices WHERE supplier=? AND invoice=? COLLATE NOCASE AND receipt<>?",r.supplier,r.invoice.trim(),r.id).isEmpty()) { "Hóa đơn nhà cung cấp đã có phiếu nhập." }
        sql.delete("tv2_invoices","receipt=?",arrayOf(r.id))
        sql.insert("tv2_invoices",0,cv("supplier" to r.supplier,"invoice" to r.invoice.trim(),"receipt" to r.id))
        val saved=r.copy(invoice=r.invoice.trim(),status="DRAFT",creator=old?.creator ?: actor.userId,approver="",approvedAt="",
            checkedBy="",checkedAt="",revision=(old?.revision ?: 0)+1)
        put(saved.id,"RECEIPT",saved.supplier,saved.status,saved,saved.revision)
        audit(actor,"DRAFT",saved.id,"Lưu phiếu nhập nháp"); saved
    }
    suspend fun checkReceipt(u: UserEntity, id: String) = change(u,"PAYMENT") { actor ->
        val r=document(id,"RECEIPT",Receipt::class.java) ?: error("Không tìm thấy phiếu.")
        require(r.status=="DRAFT") { "Chỉ đối soát phiếu nháp." }; validate(r,true)
        val checked=r.copy(checkedBy=actor.userId,checkedAt=now(),revision=r.revision+1)
        put(id,"RECEIPT",r.supplier,r.status,checked,checked.revision)
        audit(actor,"CHECK",id,"Đối soát hóa đơn và chi phí")
    }
    suspend fun approveReceipt(u: UserEntity, id: String, counted: Boolean) = change(u,"RECEIVE") { actor ->
        val r=document(id,"RECEIPT",Receipt::class.java) ?: error("Không tìm thấy phiếu.")
        if(r.status=="APPROVED") return@change
        require(r.status=="DRAFT" && r.creator!=actor.userId) { "Không tự duyệt phiếu mình lập; chỉ duyệt phiếu nháp." }
        require(counted && r.checkedBy.isNotBlank()) { "Cần kế toán đối soát chi phí và thủ kho xác nhận kiểm đếm." }
        validate(r,true)
        val cost=InboundRules.costs(r); val s=supplier(r.supplier)
        r.lines.forEach { l ->
            l.serials.forEach { serial ->
                // CONFLICT_ABORT: never replace an existing Serial asset.
                sql.insert("serials",0,cv("serialNumber" to serial,"productCode" to l.sku,"status" to "IN_STOCK",
                    "currentLocation" to l.bin,"importDate" to r.date,"unitCost" to InboundRules.input(cost.getValue(serial)),
                    "supplierName" to s.name,"qcNotes" to ("Nhập "+r.id+"; invoice "+r.invoice),
                    "dealerName" to null,"dealerId" to null,"allocatedOrderCode" to null,"lastDispatchCode" to null,"lastDispatchAt" to null))
                sql.insert("tv2_origins",0,cv("serial" to serial,"receipt" to r.id,"supplier" to r.supplier))
            }
            val p=db.productDao().getProductByCode(l.sku)!!
            val count=db.serialDao().warehouseCount(l.sku)
            db.productDao().updateProduct(p.copy(stockQuantity=count))
            l.serials.forEachIndexed { i, serial ->
                db.outboundWorkflowDao().insertMovement(StockMovementEntity(code("MOV"),"INBOUND",id,serial,l.sku,"",l.bin,
                    1,count-l.quantity+i+1,actor.fullName,now()))
            }
        }
        val done=r.copy(status="APPROVED",approver=actor.userId,approvedAt=now(),revision=r.revision+1)
        put(id,"RECEIPT",r.supplier,done.status,done,done.revision)
        entry(r.supplier,id,"INBOUND",InboundRules.totals(r).payable,actor)
        audit(actor,"RECEIVED",id,"Nhập "+cost.size+" số sê-ri; công nợ "+InboundRules.amount(InboundRules.totals(r).payable))
        event("INBOUND_RECEIVED",id,done)
    }
    suspend fun cancelReceipt(u: UserEntity, id: String, reason: String) = change(u,"DRAFT") { actor ->
        val r=document(id,"RECEIPT",Receipt::class.java) ?: error("Không tìm thấy phiếu.")
        require(r.status=="DRAFT" && reason.isNotBlank()) { "Chỉ hủy phiếu nháp; cần lý do." }
        require(r.creator==actor.userId || actor.role in setOf("WAREHOUSE_MANAGER","STORE_OWNER")) { "Không được hủy phiếu của người khác." }
        val done=r.copy(status="CANCELLED",note=r.note+"\nLý do hủy: "+reason,revision=r.revision+1)
        put(id,"RECEIPT",r.supplier,done.status,done,done.revision)
        sql.delete("tv2_invoices","receipt=?",arrayOf(id)); audit(actor,"CANCEL",id,reason)
    }
    suspend fun createPayment(u: UserEntity, supplier: String, amount: Long, method: String, reference: String, note: String) =
        change(u,"PAYMENT") { actor ->
            val s=this.supplier(supplier)
            require(amount>0 && amount<=balance(supplier)) { "Số tiền phải lớn hơn 0 và không vượt nợ phải trả hiện tại." }
            require(method in setOf("TRANSFER","CASH") && reference.isNotBlank() && note.isNotBlank()) { "Cần phương thức, mã tham chiếu và nội dung thanh toán." }
            if(method=="TRANSFER") require(s.account.isNotBlank() && s.holder.isNotBlank()) { "Thiếu tài khoản thụ hưởng." }
            require(rows("SELECT data FROM tv2_documents WHERE type='PAYMENT' AND status<>'CANCELLED'").none {
                val p=gson.fromJson(it[0],Voucher::class.java)
                p.method==method && p.reference.equals(reference.trim(),true)
            }) { "Mã tham chiếu thanh toán đã tồn tại." }
            val p=Voucher(code("PC"),supplier,amount,method,reference.trim(),note,"DRAFT",actor.userId,"",now())
            put(p.id,"PAYMENT",supplier,p.status,p); audit(actor,"PAYMENT_DRAFT",p.id,note); p
        }
    suspend fun postPayment(u: UserEntity, id: String) = change(u,"PAYMENT") { actor ->
        val p=document(id,"PAYMENT",Voucher::class.java) ?: error("Không tìm thấy phiếu chi.")
        if(p.status=="POSTED") return@change
        require(p.status=="DRAFT" && InboundRules.paymentApproval(actor.role,p.amount)) { "Khoản chi trên 50 triệu cần Chủ cửa hàng duyệt." }
        require(p.amount<=balance(p.supplier)) { "Dư nợ đã thay đổi; phiếu chi vượt số còn phải trả." }
        val done=p.copy(status="POSTED",approver=actor.userId,date=now())
        put(id,"PAYMENT",p.supplier,done.status,done); entry(p.supplier,id,"PAYMENT",-p.amount,actor)
        audit(actor,"PAYMENT",id,p.reference); event("SUPPLIER_PAYMENT",id,done)
    }
    private suspend fun validateReturn(supplier: String, serials: List<String>) {
        serials.forEach { s ->
            val serial=db.serialDao().getSerialByNumber(s) ?: error("số sê-ri không tồn tại: $s")
            require(serial.status in setOf("DEFECTIVE","DEFECT","HANG_LOI") && serial.allocatedOrderCode==null) { "số sê-ri phải ở kho lỗi, chưa giữ chỗ: $s" }
            require(rows("SELECT receipt FROM tv2_origins WHERE serial=? AND supplier=?",s,supplier).isNotEmpty()) { "số sê-ri không có phiếu nhập thành viên 2 gốc thuộc nhà cung cấp này: $s" }
            require(rows("SELECT serial FROM tv2_returned WHERE serial=?",s).isEmpty()) { "số sê-ri đã trả Nhà cung cấp: $s" }
        }
    }
    suspend fun createReturn(u: UserEntity, supplier: String, serials: List<String>, reason: String, evidence: String, credit: Long) =
        change(u,"DRAFT") { actor ->
            require(serials.isNotEmpty() && serials.distinct().size==serials.size && reason.isNotBlank() && evidence.isNotBlank() && credit>0) { "Cần số sê-ri không trùng, lý do, số biên bản/chứng từ giảm công nợ và số tiền nhà cung cấp chấp thuận." }
            this.supplier(supplier); validateReturn(supplier,serials)
            val r=SupplierReturn(code("RTN"),supplier,serials,reason,evidence,credit,"DRAFT",actor.userId,"",now())
            put(r.id,"RETURN",supplier,r.status,r); audit(actor,"RETURN_DRAFT",r.id,reason); r
        }
    suspend fun approveReturn(u: UserEntity, id: String, physicallyChecked: Boolean) = change(u,"RETURN_APPROVE") { actor ->
        val r=document(id,"RETURN",SupplierReturn::class.java) ?: error("Không tìm thấy phiếu trả.")
        if(r.status=="APPROVED") return@change
        require(r.status=="DRAFT" && r.creator!=actor.userId && physicallyChecked) { "Không tự duyệt phiếu mình lập; cần kiểm đếm và chứng từ hoàn/khấu trừ." }
        validateReturn(r.supplier,r.serials)
        r.serials.forEach { s ->
            val serial=db.serialDao().getSerialByNumber(s)!!
            db.serialDao().update(serial.copy(status="RETURNED_SUPPLIER",currentLocation="Đã trả nhà cung cấp • $id"))
            sql.insert("tv2_returned",0,cv("serial" to s,"voucher" to id))
            val p=db.productDao().getProductByCode(serial.productCode)!!
            val count=db.serialDao().warehouseCount(serial.productCode)
            db.productDao().updateProduct(p.copy(stockQuantity=count))
            db.outboundWorkflowDao().insertMovement(StockMovementEntity(code("MOV"),"RETURN_SUPPLIER",id,s,
                serial.productCode,serial.currentLocation,"NCC",-1,count,actor.fullName,now()))
        }
        val done=r.copy(status="APPROVED",approver=actor.userId,date=now())
        put(id,"RETURN",r.supplier,done.status,done); entry(r.supplier,id,"RETURN",-r.credit,actor)
        audit(actor,"RETURN",id,r.evidence); event("SUPPLIER_RETURNED",id,done)
    }
    suspend fun cancelVoucher(u: UserEntity, id: String, type: String, reason: String) = change(u,if(type=="PAYMENT") "PAYMENT" else "DRAFT") { actor ->
        require(reason.isNotBlank()) { "Cần lý do hủy." }
        if(type=="PAYMENT") {
            val p=document(id,type,Voucher::class.java) ?: error("Không tìm thấy.")
            require(p.status=="DRAFT" && (p.creator==actor.userId || actor.role=="STORE_OWNER")) { "Không được hủy chứng từ này." }
            put(id,type,p.supplier,"CANCELLED",p.copy(status="CANCELLED",note=p.note+"\nHủy: "+reason))
        } else {
            val r=document(id,type,SupplierReturn::class.java) ?: error("Không tìm thấy.")
            require(r.status=="DRAFT" && (r.creator==actor.userId || actor.role=="STORE_OWNER")) { "Không được hủy chứng từ này." }
            put(id,type,r.supplier,"CANCELLED",r.copy(status="CANCELLED",reason=r.reason+"\nHủy: "+reason))
        }
        audit(actor,"CANCEL",id,reason)
    }
}
