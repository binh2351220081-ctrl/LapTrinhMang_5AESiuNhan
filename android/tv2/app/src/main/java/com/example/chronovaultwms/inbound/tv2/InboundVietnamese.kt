package com.example.chronovaultwms.inbound.tv2

/** Human-readable Vietnamese labels. Database values and transport codes remain stable. */
object InboundVietnamese {
    fun role(code: String): String = when(code) {
        "SYSTEM_ADMIN" -> "Quản trị hệ thống"
        "STORE_OWNER" -> "Chủ cửa hàng"
        "WAREHOUSE_MANAGER" -> "Thủ kho"
        "OPERATIONS_STAFF" -> "Nhân viên nhập và xuất kho"
        "ACCOUNTANT" -> "Kế toán"
        else -> "Chưa xác định vai trò"
    }
    fun status(code: String): String = when(code) {
        "ACTIVE" -> "Đang hợp tác"
        "SUSPENDED" -> "Tạm ngừng hợp tác"
        "DRAFT" -> "Phiếu nháp"
        "APPROVED" -> "Đã phê duyệt"
        "POSTED" -> "Đã ghi nhận"
        "CANCELLED" -> "Đã hủy"
        "Tất cả" -> "Tất cả"
        else -> "Chưa xác định trạng thái"
    }
    fun method(code: String): String = when(code) {
        "TRANSFER" -> "Chuyển khoản ngân hàng"
        "CASH" -> "Thanh toán bằng tiền mặt"
        else -> "Chưa xác định phương thức"
    }
    fun kind(code: String): String = when(code) {
        "INBOUND" -> "Ghi nhận công nợ khi nhập kho"
        "PAYMENT" -> "Chi tiền thanh toán nhà cung cấp"
        "RETURN" -> "Giảm công nợ do trả hàng"
        else -> "Điều chỉnh công nợ"
    }
    fun action(code: String): String = when(code.removePrefix("TV2_")) {
        "SUPPLIER" -> "Cập nhật hồ sơ nhà cung cấp"
        "SUPPLIER_STATUS" -> "Thay đổi trạng thái hợp tác"
        "DRAFT" -> "Lưu phiếu nhập nháp"
        "CHECK" -> "Đối soát hóa đơn và chi phí"
        "RECEIVED" -> "Phê duyệt nhập kho"
        "CANCEL" -> "Hủy chứng từ nháp"
        "PAYMENT_DRAFT" -> "Lập phiếu chi nháp"
        "PAYMENT" -> "Ghi nhận chi thanh toán"
        "RETURN_DRAFT" -> "Lập phiếu trả nhà cung cấp"
        "RETURN" -> "Phê duyệt trả nhà cung cấp"
        else -> "Thao tác nghiệp vụ nhập kho"
    }
    fun person(name: String): String = name.replace(" (Store Owner)","")
    fun error(e: Throwable): String = when(e) {
        is java.time.format.DateTimeParseException -> "Ngày không hợp lệ. Hãy nhập theo thứ tự ngày/tháng/năm, ví dụ 01/12/2026."
        is NumberFormatException -> "Số lượng hoặc số tiền chưa hợp lệ. Hãy kiểm tra và nhập lại."
        is ArithmeticException -> "Số lượng hoặc số tiền quá lớn. Hãy kiểm tra và nhập lại."
        is android.database.sqlite.SQLiteConstraintException -> "Dữ liệu bị trùng hoặc không đáp ứng điều kiện lưu. Vui lòng kiểm tra mã nhà cung cấp, hóa đơn và số sê-ri."
        is android.database.sqlite.SQLiteException -> "Chưa lưu được dữ liệu. Vui lòng thử lại; chứng từ chưa được ghi nhận hoàn tất."
        else -> e.message?.takeIf { it.contains(Regex("[À-ỹĐđ]")) }
            ?: "Không thực hiện được thao tác. Vui lòng kiểm tra dữ liệu và thử lại."
    }
    fun syncError(error: String): String =
        if(error.contains("token",true) || error.contains("401") || error.contains("403"))
            "Máy chủ chưa chấp nhận mã xác thực. Vui lòng kiểm tra mã xác thực được cấp."
        else if(error.contains("ACK",true) || error.contains("xác nhận",true))
            "Máy chủ chưa xác nhận dữ liệu. Các bản ghi vẫn được giữ để gửi lại."
        else "Chưa gửi được dữ liệu. Vui lòng kiểm tra địa chỉ máy chủ và kết nối mạng; các bản ghi vẫn được giữ để gửi lại."
}
