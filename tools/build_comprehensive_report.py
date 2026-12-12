# -*- coding: utf-8 -*-
"""
Script: tools/build_comprehensive_report.py
Mục đích: Tích hợp và nâng cấp toàn diện Báo cáo Master ChronoVault WMS
đạt chuẩn 95 - 100 trang khổ giấy A4 theo đúng chuẩn Đại học Kiến trúc Đà Nẵng.
Ghi trực tiếp và duy nhất vào file:
D:\cntt\pbhb\Document\BAO_CAO_PHAN_TICH_HE_THONG_THONG_TIN_CHRONOVAULT_WMS.docx
"""

import os
import sys

# Đảm bảo đường dẫn module luôn tìm thấy thư mục gốc dự án
current_dir = os.path.dirname(os.path.abspath(__file__))
project_root = os.path.dirname(current_dir)
if project_root not in sys.path:
    sys.path.insert(0, project_root)
if current_dir not in sys.path:
    sys.path.insert(0, current_dir)

import docx
from docx import Document
from docx.shared import Inches, Pt, RGBColor
from docx.enum.text import WD_ALIGN_PARAGRAPH
from docx.enum.table import WD_TABLE_ALIGNMENT, WD_ALIGN_VERTICAL
from docx.oxml import parse_xml
from docx.oxml.ns import nsdecls

import report_data_sec1_sec3 as d13
import report_data_sec4_ipo as d4
import report_data_sec5_sec8 as d58
import report_data_expansions as exp
import report_data_reports_and_dao as rdao
import report_data_sec9_appendices as sec9

def build_master_report():
    template_path = r"D:\cntt\pbhb\Document\Mẫu báo cáo.docx"
    output_path = r"D:\cntt\pbhb\Document\BAO_CAO_PHAN_TICH_HE_THONG_THONG_TIN_CHRONOVAULT_WMS.docx"
    
    print(f"Đang mở file mẫu template: {template_path}")
    doc = Document(template_path)
    
    # Bảng màu Luxury Horology chuẩn nhận diện
    C_NAVY = RGBColor(27, 54, 93)      # #1B365D - Xanh Navy chủ đạo
    C_GOLD = RGBColor(197, 155, 39)    # #C59B27 - Vàng Gold điểm nhấn
    C_SLATE = RGBColor(51, 65, 85)     # #334155 - Xám đá đậm nội dung
    C_GRAY = RGBColor(100, 116, 139)   # #64748B - Xám ghi ghi chú
    HEX_NAVY = "1B365D"
    HEX_GOLD = "C59B27"
    HEX_ALT = "F8FAFC"
    HEX_WHITE = "FFFFFF"

    def set_cell_background(cell, hex_color):
        shading_elm = parse_xml(f'<w:shd {nsdecls("w")} w:fill="{hex_color}"/>')
        cell._tc.get_or_add_tcPr().append(shading_elm)

    def set_cell_margins(cell, top=80, bottom=80, left=90, right=90):
        tcPr = cell._tc.get_or_add_tcPr()
        tcMar = parse_xml(f'''
            <w:tcMar {nsdecls("w")}>
                <w:top w:w="{top}" w:type="dxa"/>
                <w:bottom w:w="{bottom}" w:type="dxa"/>
                <w:left w:w="{left}" w:type="dxa"/>
                <w:right w:w="{right}" w:type="dxa"/>
            </w:tcMar>
        ''')
        tcPr.append(tcMar)

    def format_row(row, bg_color, is_header=False, font_size=8.5, bold=False):
        for cell in row.cells:
            set_cell_background(cell, bg_color)
            set_cell_margins(cell, top=70, bottom=70, left=80, right=80)
            cell.vertical_alignment = WD_ALIGN_VERTICAL.CENTER
            for p in cell.paragraphs:
                p.paragraph_format.space_before = Pt(1)
                p.paragraph_format.space_after = Pt(1)
                p.paragraph_format.line_spacing = 1.15
                if is_header:
                    p.alignment = WD_ALIGN_PARAGRAPH.CENTER
                for r in p.runs:
                    r.font.name = "Arial"
                    r.font.size = Pt(font_size)
                    r.font.bold = is_header or bold
                    r.font.color.rgb = RGBColor(255, 255, 255) if is_header else C_SLATE

    def add_p_after(anchor_elem, text="", bold=False, italic=False, font_size=10, color_rgb=C_SLATE, 
                    space_before=5, space_after=5, align=WD_ALIGN_PARAGRAPH.LEFT, font_name="Arial"):
        p_xml = parse_xml(f'<w:p {nsdecls("w")}/>')
        anchor_elem.addnext(p_xml)
        p = docx.text.paragraph.Paragraph(p_xml, doc._body)
        p.paragraph_format.space_before = Pt(space_before)
        p.paragraph_format.space_after = Pt(space_after)
        p.paragraph_format.line_spacing = 1.15
        p.alignment = align
        if text:
            run = p.add_run(text)
            run.font.name = font_name
            run.font.size = Pt(font_size)
            run.font.bold = bold
            run.font.italic = italic
            if color_rgb:
                run.font.color.rgb = color_rgb
        return p, p_xml

    def add_table_after(anchor_elem, num_rows, num_cols):
        tbl = doc.add_table(num_rows, num_cols)
        anchor_elem.addnext(tbl._tbl)
        tbl.alignment = WD_TABLE_ALIGNMENT.CENTER
        return tbl, tbl._tbl

    # Lưu 11 bảng gốc của template
    orig_tables = [t for t in doc.tables]

    # =============================================================
    # BƯỚC 1: CẬP NHẬT CÁC ĐOẠN VĂN BẢN GỐC (COVER & TEXT)
    # =============================================================
    for p in doc.paragraphs:
        txt = p.text
        if "ĐỀ TÀI:" in txt:
            p.text = "ĐỀ TÀI: HỆ THỐNG QUẢN LÝ KHO & PHÂN PHỐI ĐỒNG HỒ CAO CẤP B2B (CHRONOVAULT WMS)"
            p.alignment = WD_ALIGN_PARAGRAPH.CENTER
            for r in p.runs:
                r.font.name = "Arial"; r.font.size = Pt(13); r.font.bold = True; r.font.color.rgb = C_NAVY
        elif "Người hướng dẫn khoa học" in txt:
            p.text = "Người hướng dẫn khoa học\t: TS. Đặng Hùng Vĩ"
            for r in p.runs:
                r.font.name = "Arial"; r.font.size = Pt(11); r.font.bold = True
        elif "Nhóm sinh viên thực hiện" in txt:
            p.text = "Nhóm sinh viên thực hiện\t: Nhóm 5 AE Siêu Nhân"
            for r in p.runs:
                r.font.name = "Arial"; r.font.size = Pt(11); r.font.bold = True
        elif "Lớp \t:" in txt:
            p.text = (
                "Sinh viên phụ trách báo cáo\t: Phan Bá Hải Bình (Nhóm trưởng / System Architect / MOD-01)\n"
                "Thành viên tích hợp toàn diện\t: Nguyễn Đắc Quân (TV2 - MOD-02), Tô Đức Thảo (TV3 - MOD-03), Võ Công Tâm (TV4 - MOD-04), Trần Công Tú (TV5 - MOD-05)\n"
                "Quy mô dự án\t\t\t: Tích hợp hoàn hảo 5/5 phân hệ cốt lõi (100% đề tài ChronoVault WMS)"
            )
            for r in p.runs:
                r.font.name = "Arial"; r.font.size = Pt(10)
        elif "Khóa\t: 2023" in txt:
            p.text = "Khóa\t\t\t\t: 2023 - 2026\nHọc phần\t\t\t: Phân Tích Hệ Thống Thông Tin & Lập Trình Mạng"
            for r in p.runs:
                r.font.name = "Arial"; r.font.size = Pt(10)
        elif "Tên ứng dụng (đề xuất):" in txt:
            p.text = "Tên ứng dụng: Hệ Thống Quản Lý Kho & Phân Phối Đồng Hồ Cao Cấp B2B (ChronoVault WMS)"
            for r in p.runs:
                r.font.name = "Arial"; r.font.size = Pt(11); r.font.bold = True; r.font.color.rgb = C_NAVY
        elif "Bao gồm 3 thành phần:" in txt:
            p.text = (
                d13.SEC1_3_COMPONENTS_TEXT + "\n\n" +
                exp.SEC1_THEORETICAL_FOUNDATIONS + "\n\n" +
                exp.SEC1_COMPREHENSIVE_SOFTWARE_REVIEWS
            )
            for r in p.runs:
                r.font.name = "Arial"; r.font.size = Pt(9.5); r.font.color.rgb = C_SLATE
        elif "Đưa ra bảng so sánh khoảng 3-5 phần mềm" in txt:
            p.text = (
                "1.3. BẢNG SO SÁNH ĐỐI CHIẾU 5 HỆ THỐNG PHẦN MỀM LIÊN QUAN TRÊN THỊ TRƯỜNG\n"
                "(Minh chứng tính cấp thiết, cơ sở lý luận và định hình chức năng đặc thù cho ChronoVault WMS):"
            )
            for r in p.runs:
                r.font.name = "Arial"; r.font.size = Pt(10.5); r.font.bold = True; r.font.color.rgb = C_NAVY
        elif "Phân hệ" == txt.strip():
            p.text = d4.SEC4_DECOMPOSITION_TREE
            for r in p.runs:
                r.font.name = "Consolas"; r.font.size = Pt(8); r.font.color.rgb = C_NAVY
        elif "└── Chức năng" in txt or "└── Chức năng cấp 1" in txt or "└── Chức năng cấp n (Module)" in txt:
            p.text = ""
        elif "Mã Module: [MOD-XX-YY]" in txt:
            p.text = (
                "Module IPO 1: MOD-01-02 — Khai báo Danh mục Sản phẩm Đồng hồ Cao cấp & Thiết lập Tỷ lệ Quy đổi ĐVT\n"
                "Thuộc phân hệ: MOD-01 (Quản trị Hệ thống & Danh mục Luxury Horology — Phan Bá Hải Bình phụ trách)\n"
                "Mức độ ưu tiên: Cao (Bắt buộc hoàn thành)"
            )
            for r in p.runs:
                r.font.name = "Arial"; r.font.size = Pt(10); r.font.bold = True; r.font.color.rgb = C_NAVY
        elif "Bảng: [tên_bảng]" in txt:
            p.text = "6.2.1. Chi tiết thuộc tính bảng `products` (Danh mục Sản phẩm Đồng hồ Cao cấp & Cấu hình ĐVT Quy đổi — TV1 Bình):"
            for r in p.runs:
                r.font.name = "Arial"; r.font.size = Pt(10.5); r.font.bold = True; r.font.color.rgb = C_NAVY
        elif "[Bảng A] 1 ──── N [Bảng B]" in txt:
            p.text = (
                "SƠ ĐỒ MỐI QUAN HỆ CƠ SỞ DỮ LIỆU CỐT LÕI (CORE ROOM DATABASE v4 RELATIONSHIPS):\n\n"
                "• [brands] 1 ──────────── N [products] (Một thương hiệu chế tác nhiều mẫu đồng hồ xa xỉ)\n"
                "• [products] 1 ────────── N [serials] (Một mẫu đồng hồ có nhiều mã Serial định danh đích danh 100%)\n"
                "• [suppliers] 1 ───────── N [inbound_receipts] (Một nhà cung cấp phát hành nhiều chứng từ nhập hàng)\n"
                "• [inbound_receipts] 1 ── N [serials] (Một phiếu nhập chứa danh sách Serial thực nhận đã phân bổ giá vốn)\n"
                "• [suppliers] 1 ───────── N [payment_vouchers] (Một nhà cung cấp tiếp nhận nhiều phiếu chi giảm trừ nợ)\n"
                "• [dealers] 1 ─────────── N [outbound_orders] (Một đại lý tiếp nhận nhiều lệnh xuất phân phối)\n"
                "• [outbound_orders] 1 ─── N [serials] (Một lệnh xuất khóa giữ chỗ và xuất kho đích danh các Serial)\n"
                "• [bin_locations] 1 ───── N [serials] (Một ô kệ trong tủ an toàn K1/K2 lưu trữ nhiều mã Serial)\n"
                "• [users] 1 ───────────── N [system_audit_logs] (Mỗi tài khoản nhân viên lưu vết toàn bộ nhật ký thao tác)"
            )
            for r in p.runs:
                r.font.name = "Consolas"; r.font.size = Pt(9); r.font.color.rgb = C_NAVY
        elif "[Bảng A] N ──── M [Bảng C]" in txt or "[Bảng B] 1 ──── 1 [Bảng D]" in txt:
            p.text = ""

    # =============================================================
    # BƯỚC 2: CẬP NHẬT 11 BẢNG GỐC CỦA TEMPLATE
    # =============================================================

    # TABLE 1 (orig_tables[0]): ĐẶC TẢ YÊU CẦU CHỨC NĂNG (Mục 2) - 35 FRs
    t1 = orig_tables[0]
    format_row(t1.rows[0], HEX_NAVY, is_header=True)
    while len(t1.rows) > 1:
        tr = t1.rows[-1]._tr
        tr.getparent().remove(tr)
        
    for row_idx, item in enumerate(d13.SEC2_FR_DATA):
        row = t1.add_row()
        for c_idx, val in enumerate(item):
            row.cells[c_idx].text = val
        bg = HEX_WHITE if row_idx % 2 == 0 else HEX_ALT
        format_row(row, bg, is_header=False, font_size=8.5)
        row.cells[0].paragraphs[0].alignment = WD_ALIGN_PARAGRAPH.CENTER
        row.cells[3].paragraphs[0].alignment = WD_ALIGN_PARAGRAPH.CENTER

    # TABLE 2 (orig_tables[1]): DANH SÁCH ĐỐI TƯỢNG (ENTITIES - Mục 3.1) - 16 Thực thể đầy đủ 5 cột
    t2 = orig_tables[1]
    format_row(t2.rows[0], HEX_NAVY, is_header=True)
    while len(t2.rows) > 1:
        tr = t2.rows[-1]._tr
        tr.getparent().remove(tr)
        
    for row_idx, item in enumerate(d13.SEC3_ENTITIES_DATA):
        row = t2.add_row()
        for c_idx, val in enumerate(item):
            row.cells[c_idx].text = val
        bg = HEX_WHITE if row_idx % 2 == 0 else HEX_ALT
        format_row(row, bg, is_header=False, font_size=8.5)
        row.cells[0].paragraphs[0].alignment = WD_ALIGN_PARAGRAPH.CENTER
        row.cells[0].paragraphs[0].runs[0].font.bold = True

    # TABLE 3 (orig_tables[2]): PHÂN HỆ (NHÓM CHỨC NĂNG - Mục 3.2) - 5 Phân hệ
    t3 = orig_tables[2]
    format_row(t3.rows[0], HEX_NAVY, is_header=True)
    while len(t3.rows) > 1:
        tr = t3.rows[-1]._tr
        tr.getparent().remove(tr)

    for row_idx, item in enumerate(d13.SEC3_SUBSYSTEMS_DATA):
        row = t3.add_row()
        for c_idx, val in enumerate(item):
            row.cells[c_idx].text = val
        bg = HEX_WHITE if row_idx % 2 == 0 else HEX_ALT
        format_row(row, bg, is_header=False, font_size=8.5)
        row.cells[0].paragraphs[0].alignment = WD_ALIGN_PARAGRAPH.CENTER
        row.cells[0].paragraphs[0].runs[0].font.bold = True

    # TABLE 4 (orig_tables[3]): MÔ TẢ MODULE IPO 1 (Mục 4.2 - MOD-01-02 Bình)
    t4 = orig_tables[3]
    format_row(t4.rows[0], HEX_NAVY, is_header=True)
    ipo1 = d4.SEC4_15_IPOS[1] # MOD-01-02
    t4_data = [
        ("Mã & Tên Module", f"{ipo1['module_code']} — {ipo1['name']}"),
        ("Tác nhân (Actor)", ipo1["actor"]),
        ("Mức độ ưu tiên", ipo1["priority"]),
        ("Tiền điều kiện", ipo1["preconditions"]),
        ("Dữ liệu đầu vào (Input)", ipo1["input"]),
        ("Quy trình xử lý (Process)", ipo1["process"]),
        ("Dữ liệu đầu ra (Output)", ipo1["output"]),
        ("Hậu điều kiện", ipo1["postconditions"]),
        ("Quy tắc nghiệp vụ", ipo1["rules"])
    ]
    while len(t4.rows) > 1:
        tr = t4.rows[-1]._tr
        tr.getparent().remove(tr)
    for row_idx, item in enumerate(t4_data):
        row = t4.add_row()
        row.cells[0].text = item[0]
        row.cells[1].text = item[1]
        bg = HEX_WHITE if row_idx % 2 == 0 else HEX_ALT
        format_row(row, bg, is_header=False, font_size=8.5)
        row.cells[0].paragraphs[0].runs[0].font.bold = True

    # TABLE 5 (orig_tables[4]): MA TRẬN CRUD (Mục 5.1) - Đầy đủ 21 dòng
    t5 = orig_tables[4]
    format_row(t5.rows[0], HEX_NAVY, is_header=True)
    while len(t5.rows) > 1:
        tr = t5.rows[-1]._tr
        tr.getparent().remove(tr)

    for row_idx, item in enumerate(d58.SEC5_CRUD_MATRIX_DATA[1:]):
        row = t5.add_row()
        for c_idx, val in enumerate(item):
            row.cells[c_idx].text = val
        bg = HEX_WHITE if row_idx % 2 == 0 else HEX_ALT
        format_row(row, bg, is_header=False, font_size=8)
        row.cells[0].paragraphs[0].runs[0].font.bold = True

    # TABLE 6 (orig_tables[5]): MÔ TẢ LUỒNG DỮ LIỆU CHÍNH (Mục 5.2) - DF-01 -> DF-15
    t6 = orig_tables[5]
    format_row(t6.rows[0], HEX_NAVY, is_header=True)
    while len(t6.rows) > 1:
        tr = t6.rows[-1]._tr
        tr.getparent().remove(tr)

    for row_idx, item in enumerate(d58.SEC5_DATA_FLOWS_DATA[1:]):
        row = t6.add_row()
        for c_idx, val in enumerate(item):
            row.cells[c_idx].text = val
        bg = HEX_WHITE if row_idx % 2 == 0 else HEX_ALT
        format_row(row, bg, is_header=False, font_size=8)
        row.cells[0].paragraphs[0].alignment = WD_ALIGN_PARAGRAPH.CENTER
        row.cells[0].paragraphs[0].runs[0].font.bold = True

    # TABLE 7 (orig_tables[6]): DANH SÁCH BẢNG CƠ SỞ DỮ LIỆU (Mục 6.1) - 18 Bảng
    t7 = orig_tables[6]
    format_row(t7.rows[0], HEX_NAVY, is_header=True)
    while len(t7.rows) > 1:
        tr = t7.rows[-1]._tr
        tr.getparent().remove(tr)

    for row_idx, item in enumerate(d58.SEC6_TABLE_LIST_DATA[1:]):
        row = t7.add_row()
        for c_idx, val in enumerate(item):
            row.cells[c_idx].text = val
        bg = HEX_WHITE if row_idx % 2 == 0 else HEX_ALT
        format_row(row, bg, is_header=False, font_size=8)
        row.cells[0].paragraphs[0].runs[0].font.name = "Consolas"
        row.cells[0].paragraphs[0].runs[0].font.bold = True

    # TABLE 8 (orig_tables[7]): CHI TIẾT THUỘC TÍNH BẢNG 'products' (Mục 6.2.1)
    t8 = orig_tables[7]
    format_row(t8.rows[0], HEX_NAVY, is_header=True)
    while len(t8.rows) > 1:
        tr = t8.rows[-1]._tr
        tr.getparent().remove(tr)

    for row_idx, item in enumerate(d58.SEC6_DATA_DICTIONARIES["products"]):
        row = t8.add_row()
        for c_idx, val in enumerate(item):
            row.cells[c_idx].text = val
        bg = HEX_WHITE if row_idx % 2 == 0 else HEX_ALT
        format_row(row, bg, is_header=False, font_size=8)
        row.cells[0].paragraphs[0].runs[0].font.name = "Consolas"
        row.cells[0].paragraphs[0].runs[0].font.bold = True
        row.cells[2].paragraphs[0].alignment = WD_ALIGN_PARAGRAPH.CENTER

    # TABLE 9 (orig_tables[8]): PHÂN CÔNG VAI TRÒ TRONG NHÓM (Mục 7.1)
    t9 = orig_tables[8]
    format_row(t9.rows[0], HEX_NAVY, is_header=True)
    while len(t9.rows) > 1:
        tr = t9.rows[-1]._tr
        tr.getparent().remove(tr)

    for row_idx, item in enumerate(d58.SEC7_ROLES_DATA[1:]):
        row = t9.add_row()
        for c_idx, val in enumerate(item):
            row.cells[c_idx].text = val
        bg = HEX_WHITE if row_idx % 2 == 0 else HEX_ALT
        format_row(row, bg, is_header=False, font_size=8.5)
        row.cells[0].paragraphs[0].alignment = WD_ALIGN_PARAGRAPH.CENTER
        row.cells[3].paragraphs[0].runs[0].font.bold = True

    # TABLE 10 (orig_tables[9]): CÁCH THỨC CHIA CÔNG VIỆC THEO GIAI ĐOẠN (Mục 7.2)
    t10 = orig_tables[9]
    format_row(t10.rows[0], HEX_NAVY, is_header=True)
    while len(t10.rows) > 1:
        tr = t10.rows[-1]._tr
        tr.getparent().remove(tr)

    for row_idx, item in enumerate(d58.SEC7_PHASES_DATA[1:]):
        row = t10.add_row()
        for c_idx, val in enumerate(item):
            row.cells[c_idx].text = val
        bg = HEX_WHITE if row_idx % 2 == 0 else HEX_ALT
        format_row(row, bg, is_header=False, font_size=8.5)
        row.cells[0].paragraphs[0].runs[0].font.bold = True

    # TABLE 11 (orig_tables[10]): THEO DÕI TIẾN ĐỘ CÔNG VIỆC 12 TUẦN (Mục 7.3)
    t11 = orig_tables[10]
    format_row(t11.rows[0], HEX_NAVY, is_header=True)
    while len(t11.rows) > 1:
        tr = t11.rows[-1]._tr
        tr.getparent().remove(tr)

    for row_idx, item in enumerate(d58.SEC7_WORK_LOG_DATA[1:]):
        row = t11.add_row()
        for c_idx, val in enumerate(item):
            row.cells[c_idx].text = val
        bg = HEX_WHITE if row_idx % 2 == 0 else HEX_ALT
        format_row(row, bg, is_header=False, font_size=8)
        row.cells[0].paragraphs[0].alignment = WD_ALIGN_PARAGRAPH.CENTER
        row.cells[3].paragraphs[0].alignment = WD_ALIGN_PARAGRAPH.CENTER

    # =============================================================
    # BƯỚC 3: CHÈN CÁC NỘI DUNG VÀ BẢNG BỔ SUNG
    # =============================================================

    # 3.1. Chèn Bảng 1.1: So sánh 5 phần mềm (ngay sau đoạn Bảng so sánh ở Mục 1)
    compare_p = None
    for p in doc.paragraphs:
        if "1.3. BẢNG SO SÁNH ĐỐI CHIẾU 5 HỆ THỐNG PHẦN MỀM" in p.text:
            compare_p = p
            break
            
    if compare_p:
        tbl_comp, anchor_comp = add_table_after(compare_p._p, len(d13.SEC1_COMPARISON_TABLE_DATA), 6)
        # Header
        headers = d13.SEC1_COMPARISON_TABLE_DATA[0]
        for c_idx, h in enumerate(headers):
            tbl_comp.rows[0].cells[c_idx].text = h
        format_row(tbl_comp.rows[0], HEX_NAVY, is_header=True, font_size=8)
        
        # Data rows
        for r_idx, row_data in enumerate(d13.SEC1_COMPARISON_TABLE_DATA[1:]):
            row = tbl_comp.rows[r_idx + 1]
            for c_idx, val in enumerate(row_data):
                row.cells[c_idx].text = val
            bg = HEX_WHITE if r_idx % 2 == 0 else HEX_ALT
            format_row(row, bg, is_header=False, font_size=7.5)
            row.cells[0].paragraphs[0].runs[0].font.bold = True
            row.cells[5].paragraphs[0].runs[0].font.bold = True
            
        # Thêm đoạn văn bản 1.4 Scoping ngay sau bảng so sánh
        p_scoping, anchor_comp = add_p_after(anchor_comp, d13.SEC1_SCOPING_TEXT, 
                                             font_size=9.5, color_rgb=C_SLATE, space_before=10, space_after=10)

        # Thêm Phân tích Ma trận SWOT Chiến lược
        p_swot_title, anchor_comp = add_p_after(anchor_comp, sec9.SEC1_SWOT_ANALYSIS_TEXT,
                                                font_size=9.5, color_rgb=C_SLATE, space_before=10, space_after=6)
        tbl_swot, anchor_comp = add_table_after(anchor_comp, len(sec9.SEC1_SWOT_TABLE_DATA) + 1, 2)
        for c_idx, h in enumerate(sec9.SEC1_SWOT_TABLE_HEADERS):
            tbl_swot.rows[0].cells[c_idx].text = h
        format_row(tbl_swot.rows[0], HEX_NAVY, is_header=True, font_size=8.5)
        for r_idx, row_vals in enumerate(sec9.SEC1_SWOT_TABLE_DATA):
            row = tbl_swot.rows[r_idx + 1]
            row.cells[0].text = row_vals[0]
            row.cells[1].text = row_vals[1]
            bg = HEX_WHITE if r_idx % 2 == 0 else HEX_ALT
            format_row(row, bg, is_header=False, font_size=8)
            row.cells[0].paragraphs[0].runs[0].font.bold = True

        # Thêm Phân tích TCO & ROI 5 năm
        p_tco_title, anchor_comp = add_p_after(anchor_comp, sec9.SEC1_TCO_ROI_TEXT,
                                               font_size=9.5, color_rgb=C_SLATE, space_before=10, space_after=6)
        tbl_tco, anchor_comp = add_table_after(anchor_comp, len(sec9.SEC1_TCO_TABLE_DATA) + 1, 4)
        for c_idx, h in enumerate(sec9.SEC1_TCO_TABLE_HEADERS):
            tbl_tco.rows[0].cells[c_idx].text = h
        format_row(tbl_tco.rows[0], HEX_NAVY, is_header=True, font_size=8)
        for r_idx, row_vals in enumerate(sec9.SEC1_TCO_TABLE_DATA):
            row = tbl_tco.rows[r_idx + 1]
            for c_idx, val in enumerate(row_vals):
                row.cells[c_idx].text = val
            bg = HEX_WHITE if r_idx % 2 == 0 else HEX_ALT
            format_row(row, bg, is_header=False, font_size=7.5)
            row.cells[0].paragraphs[0].runs[0].font.bold = True

    # 3.2. Chèn Bảng NFR (Yêu cầu phi chức năng) ngay sau Table 1 (FR table)
    anchor_fr = orig_tables[0]._tbl
    p_nfr_title, anchor_nfr = add_p_after(anchor_fr, 
        "\n2.2. BẢNG ĐẶC TẢ YÊU CẦU PHI CHỨC NĂNG (NON-FUNCTIONAL REQUIREMENTS - NFR):\n"
        "Hệ thống thiết lập 10 tiêu chuẩn phi chức năng bảo đảm tính an ninh, toàn vẹn và công thái học:",
        bold=True, font_size=10.5, color_rgb=C_NAVY, space_before=12, space_after=6)
    
    tbl_nfr, anchor_nfr = add_table_after(anchor_nfr, len(d13.SEC2_NFR_DATA) + 1, 5)
    nfr_headers = ["Mã NFR", "Tên tiêu chuẩn", "Nội dung đặc tả kỹ thuật chi tiết", "Ưu tiên", "Giải pháp công nghệ áp dụng"]
    for c_idx, h in enumerate(nfr_headers):
        tbl_nfr.rows[0].cells[c_idx].text = h
    format_row(tbl_nfr.rows[0], HEX_NAVY, is_header=True, font_size=8.5)
    
    for r_idx, row_data in enumerate(d13.SEC2_NFR_DATA):
        row = tbl_nfr.rows[r_idx + 1]
        for c_idx, val in enumerate(row_data):
            row.cells[c_idx].text = val
        bg = HEX_WHITE if r_idx % 2 == 0 else HEX_ALT
        format_row(row, bg, is_header=False, font_size=8)
        row.cells[0].paragraphs[0].alignment = WD_ALIGN_PARAGRAPH.CENTER
        row.cells[0].paragraphs[0].runs[0].font.bold = True
        row.cells[3].paragraphs[0].alignment = WD_ALIGN_PARAGRAPH.CENTER

    # 3.3. Chèn 14 Bảng IPO còn lại và các nội dung chuyên sâu sau Table 4 (IPO 1)
    anchor_ipo = orig_tables[3]._tbl
    
    # Duyệt qua 14 IPO còn lại (index 0, 2..14)
    ipo_indices = [0] + list(range(2, 15))
    for idx in ipo_indices:
        ipo_item = d4.SEC4_15_IPOS[idx]
        p_ipo_header, anchor_ipo = add_p_after(anchor_ipo, 
            f"\n{ipo_item['title']}\n"
            f"Mã Module: {ipo_item['module_code']} — Tên chức năng: {ipo_item['name']}\n"
            f"Tác nhân: {ipo_item['actor']} | Ưu tiên: {ipo_item['priority']}",
            bold=True, font_size=10, color_rgb=C_NAVY, space_before=10, space_after=4)
        
        tbl_ipo, anchor_ipo = add_table_after(anchor_ipo, 7, 2)
        tbl_ipo.rows[0].cells[0].text = "Hạng mục"
        tbl_ipo.rows[0].cells[1].text = "Nội dung phân tích chi tiết"
        format_row(tbl_ipo.rows[0], HEX_NAVY, is_header=True, font_size=8.5)
        
        ipo_rows = [
            ("Tiền điều kiện", ipo_item["preconditions"]),
            ("Dữ liệu đầu vào (Input)", ipo_item["input"]),
            ("Quy trình xử lý (Process)", ipo_item["process"]),
            ("Dữ liệu đầu ra (Output)", ipo_item["output"]),
            ("Hậu điều kiện", ipo_item["postconditions"]),
            ("Quy tắc nghiệp vụ & Ràng buộc", ipo_item["rules"])
        ]
        for r_idx, (cat, val) in enumerate(ipo_rows):
            row = tbl_ipo.rows[r_idx + 1]
            row.cells[0].text = cat
            row.cells[1].text = val
            bg = HEX_WHITE if r_idx % 2 == 0 else HEX_ALT
            format_row(row, bg, is_header=False, font_size=8)
            row.cells[0].paragraphs[0].runs[0].font.bold = True

    # 3.4. Chèn 5 Bảng Đặc tả Ca sử dụng (Use Case Specifications)
    p_uc_title, anchor_ipo = add_p_after(anchor_ipo,
        "\n4.3. ĐẶC TẢ CA SỬ DỤNG CHI TIẾT (USE CASE SPECIFICATIONS):\n"
        "Dưới đây là đặc tả chi tiết 5 ca sử dụng cốt lõi đại diện cho các luồng nghiệp vụ xương sống của hệ thống:",
        bold=True, font_size=10.5, color_rgb=C_NAVY, space_before=12, space_after=6)
    
    for uc in d4.SEC4_USE_CASES_DATA:
        p_uc, anchor_ipo = add_p_after(anchor_ipo, f"Ca sử dụng {uc['code']}: {uc['name']}", 
                                      bold=True, font_size=9.5, color_rgb=C_GOLD, space_before=6, space_after=2)
        tbl_uc, anchor_ipo = add_table_after(anchor_ipo, 6, 2)
        tbl_uc.rows[0].cells[0].text = "Thuộc tính ca sử dụng"
        tbl_uc.rows[0].cells[1].text = "Đặc tả chi tiết"
        format_row(tbl_uc.rows[0], HEX_NAVY, is_header=True, font_size=8.5)
        
        uc_rows = [
            ("Tác nhân thực hiện", uc["actor"]),
            ("Tiền điều kiện", uc["pre"]),
            ("Luồng sự kiện chính (Main Flow)", uc["main_flow"]),
            ("Các luồng rẽ nhánh & Ngoại lệ", uc["alt_flow"]),
            ("Hậu điều kiện", uc["post"])
        ]
        for r_idx, (k, v) in enumerate(uc_rows):
            row = tbl_uc.rows[r_idx + 1]
            row.cells[0].text = k
            row.cells[1].text = v
            bg = HEX_WHITE if r_idx % 2 == 0 else HEX_ALT
            format_row(row, bg, is_header=False, font_size=8)
            row.cells[0].paragraphs[0].runs[0].font.bold = True

    # 3.5. Chèn Bảng Bộ 21 Test Cases Kiểm nghiệm Thực tế
    p_tc_title, anchor_ipo = add_p_after(anchor_ipo,
        "\n4.4. BỘ 21 KỊCH BẢN KIỂM THỬ THỰC NGHIỆM ĐA PHÂN HỆ (TEST CASES):\n"
        "Kết quả kiểm thử thực tế trên máy ảo Pixel 7 Pro và thiết bị thật xác nhận hệ thống vận hành hoàn hảo:",
        bold=True, font_size=10.5, color_rgb=C_NAVY, space_before=12, space_after=6)
    
    tbl_tc, anchor_ipo = add_table_after(anchor_ipo, len(d4.SEC4_TEST_CASES_DATA) + 1, 4)
    tc_headers = ["Mã TC", "Mục tiêu kiểm thử nghiệp vụ", "Kịch bản dữ liệu & Thao tác", "Kết quả thực tế & Đánh giá"]
    for c_idx, h in enumerate(tc_headers):
        tbl_tc.rows[0].cells[c_idx].text = h
    format_row(tbl_tc.rows[0], HEX_NAVY, is_header=True, font_size=8.5)
    
    for r_idx, tc_item in enumerate(d4.SEC4_TEST_CASES_DATA):
        row = tbl_tc.rows[r_idx + 1]
        for c_idx, val in enumerate(tc_item):
            row.cells[c_idx].text = val
        bg = HEX_WHITE if r_idx % 2 == 0 else HEX_ALT
        format_row(row, bg, is_header=False, font_size=8)
        row.cells[0].paragraphs[0].alignment = WD_ALIGN_PARAGRAPH.CENTER
        row.cells[0].paragraphs[0].runs[0].font.bold = True

    # 3.5.1. Chèn Phân tích Kiến trúc Nghiệp vụ & Kỹ thuật Chuyên sâu 5 Phân hệ
    p_deep, anchor_ipo = add_p_after(anchor_ipo, exp.SEC4_DEEP_TECHNICAL_5_SUBSYSTEMS,
                                     font_size=9.5, color_rgb=C_SLATE, space_before=14, space_after=10)

    # 3.5.2. Chèn 4 Luồng Trình tự Kỹ thuật Sequence Flows và 9 Báo cáo Quản trị (ngay sau Table 6 - Data Flows)
    anchor_t6 = t6._tbl
    p_sf_title, anchor_t6 = add_p_after(anchor_t6, rdao.SEC5_DETAILED_SEQUENCE_FLOWS,
                                        font_size=9.5, color_rgb=C_SLATE, space_before=14, space_after=10)
    
    p_rep_title, anchor_t6 = add_p_after(anchor_t6,
        "\n5.4. ĐẶC TẢ CHI TIẾT 9 BÁO CÁO QUẢN TRỊ VÀ BẢNG MẪU DỮ LIỆU THỰC TẾ (BC01 -> BC09):\n"
        "Dưới đây là đặc tả chi tiết mẫu biểu và dữ liệu đối soát của 9 báo cáo cốt lõi trong phân hệ 5:",
        bold=True, font_size=10.5, color_rgb=C_NAVY, space_before=14, space_after=6)
    
    for rep in rdao.SEC5_9_REPORT_SPECS:
        p_rep_head, anchor_t6 = add_p_after(anchor_t6,
            f"\n{rep['code']} - {rep['title']}\n"
            f"Mục đích nghiệp vụ & Đối soát: {rep['purpose']}",
            bold=True, font_size=9.5, color_rgb=C_GOLD, space_before=8, space_after=4)
        
        num_rows = len(rep["rows"]) + 1
        num_cols = len(rep["headers"])
        tbl_rep, anchor_t6 = add_table_after(anchor_t6, num_rows, num_cols)
        
        for c_idx, col_name in enumerate(rep["headers"]):
            tbl_rep.rows[0].cells[c_idx].text = col_name
        format_row(tbl_rep.rows[0], HEX_NAVY, is_header=True, font_size=7.5)
        
        for r_idx, row_vals in enumerate(rep["rows"]):
            row = tbl_rep.rows[r_idx + 1]
            for c_idx, val in enumerate(row_vals):
                row.cells[c_idx].text = str(val)
            bg = HEX_WHITE if r_idx % 2 == 0 else HEX_ALT
            format_row(row, bg, is_header=False, font_size=7)

    # 3.6. Chèn 15 Bảng Từ điển Dữ liệu còn lại sau Table 8 (Product dictionary)
    anchor_dict = orig_tables[7]._tbl
    dict_tables_to_add = [
        ("users", "6.2.2. Chi tiết thuộc tính bảng `users` (Tài khoản người dùng & Phân quyền RBAC — TV1 Bình):"),
        ("roles", "6.2.3. Chi tiết thuộc tính bảng `roles` (Vai trò phân quyền hệ thống — TV1 Bình):"),
        ("brands", "6.2.4. Chi tiết thuộc tính bảng `brands` (Danh mục thương hiệu đồng hồ xa xỉ — TV1 Bình):"),
        ("units_of_measure", "6.2.5. Chi tiết thuộc tính bảng `units_of_measure` (Quy cách ĐVT đóng gói đa cấp — TV1 Bình):"),
        ("suppliers", "6.2.6. Chi tiết thuộc tính bảng `suppliers` (Nhà cung cấp quốc tế & Sổ nợ phải trả — TV2 Quân):"),
        ("inbound_receipts", "6.2.7. Chi tiết thuộc tính bảng `inbound_receipts` (Phiếu nhập kho lô hàng & Phân bổ chi phí — TV2 Quân):"),
        ("inbound_receipt_details", "6.2.8. Chi tiết thuộc tính bảng `inbound_receipt_details` (Chi tiết dòng hàng nhập — TV2 Quân):"),
        ("serials", "6.2.9. Chi tiết thuộc tính bảng `serials` (Định danh Serial 100% & Giá vốn đích danh — TV1 & TV2):"),
        ("dealers", "6.2.10. Chi tiết thuộc tính bảng `dealers` (Đại lý phân phối B2B & Hạn mức tín dụng — TV3 Thảo):"),
        ("outbound_orders", "6.2.11. Chi tiết thuộc tính bảng `outbound_orders` (Lệnh xuất kho B2B & Khóa giữ chỗ Reservation — TV3 Thảo):"),
        ("outbound_order_details", "6.2.12. Chi tiết thuộc tính bảng `outbound_order_details` (Chi tiết đơn xuất kho đại lý — TV3 Thảo):"),
        ("dealer_receipts", "6.2.13. Chi tiết thuộc tính bảng `dealer_receipts` (Phiếu thu tiền đại lý thanh toán công nợ — TV3 Thảo):"),
        ("payment_vouchers", "6.2.14. Chi tiết thuộc tính bảng `payment_vouchers` (Ủy nhiệm chi thanh toán nợ Nhà cung cấp — TV2 & TV5):"),
        ("bin_locations", "6.2.15. Chi tiết thuộc tính bảng `bin_locations` (Ma trận ngăn kệ tủ sắt K1/K2 & Màu sắc cảnh báo — TV4 Tâm):"),
        ("stock_audits", "6.2.16. Chi tiết thuộc tính bảng `stock_audits` (Đợt kiểm kê kho 5 bước & Biên bản đối soát — TV4 Tâm):")
    ]
    
    for tbl_name, tbl_header_text in dict_tables_to_add:
        p_dict_head, anchor_dict = add_p_after(anchor_dict, f"\n{tbl_header_text}",
                                              bold=True, font_size=10, color_rgb=C_NAVY, space_before=8, space_after=3)
        cols_data = d58.SEC6_DATA_DICTIONARIES[tbl_name]
        tbl_dict, anchor_dict = add_table_after(anchor_dict, len(cols_data) + 1, 6)
        dict_headers = ["Tên cột", "Kiểu dữ liệu", "Null", "Default", "Mô tả nghiệp vụ", "Ràng buộc & Khóa"]
        for c_idx, h in enumerate(dict_headers):
            tbl_dict.rows[0].cells[c_idx].text = h
        format_row(tbl_dict.rows[0], HEX_NAVY, is_header=True, font_size=8)
        
        for r_idx, col_row in enumerate(cols_data):
            row = tbl_dict.rows[r_idx + 1]
            for c_idx, val in enumerate(col_row):
                row.cells[c_idx].text = val
            bg = HEX_WHITE if r_idx % 2 == 0 else HEX_ALT
            format_row(row, bg, is_header=False, font_size=7.5)
            row.cells[0].paragraphs[0].runs[0].font.name = "Consolas"
            row.cells[0].paragraphs[0].runs[0].font.bold = True
            row.cells[2].paragraphs[0].alignment = WD_ALIGN_PARAGRAPH.CENTER

    # 3.6.1. Chèn Toàn văn SQL DDL và Chiến lược Index tối ưu hóa CSDL
    p_ddl, anchor_dict = add_p_after(anchor_dict, exp.SEC6_SQL_DDL_AND_CORE_ARCHITECTURE,
                                     font_size=9.5, color_rgb=C_SLATE, space_before=14, space_after=10)

    # 3.6.2. Chèn Đặc tả 16 Room DAO Interfaces và Thuật toán Truy vấn CSDL
    p_dao, anchor_dict = add_p_after(anchor_dict, rdao.SEC6_ROOM_DAO_SPECIFICATIONS,
                                     font_size=9, color_rgb=C_SLATE, space_before=14, space_after=10)

    # 3.6.3. Chèn Hướng dẫn Cài đặt, Triển khai và Cẩm nang Vận hành Hệ thống
    anchor_t11 = t11._tbl
    p_deploy, anchor_t11 = add_p_after(anchor_t11, rdao.SEC7_DEPLOYMENT_AND_USER_GUIDE,
                                       font_size=9.5, color_rgb=C_SLATE, space_before=14, space_after=10)

    # 3.7. Chèn Bộ 8 Câu hỏi & Trả lời phản biện chuyên sâu vào cuối tài liệu (Mục 8)
    anchor_end = doc.paragraphs[-1]._p
    p_sec8_title, anchor_end = add_p_after(anchor_end,
        "\n8. BỘ CÂU HỎI VÀ TRẢ LỜI PHẢN BIỆN BẢO VỆ ĐỒ ÁN CHUYÊN SÂU\n"
        "(Tài liệu học thuật bảo vệ trước Hội đồng chấm Đồ án tốt nghiệp / Học phần Hệ thống thông tin):\n",
        bold=True, font_size=11, color_rgb=C_NAVY, space_before=16, space_after=8)
    
    for q_idx, (q_text, a_text) in enumerate(d58.SEC8_DEFENSE_QA_DATA):
        p_q, anchor_end = add_p_after(anchor_end, f"8.{q_idx + 1}. {q_text}", 
                                      bold=True, font_size=10, color_rgb=C_NAVY, space_before=10, space_after=4)
        p_a, anchor_end = add_p_after(anchor_end, a_text, 
                                      bold=False, font_size=9.5, color_rgb=C_SLATE, space_before=0, space_after=8)

    # 3.8. Chèn Mục 9: Quản trị Rủi ro & Ma trận Rủi ro Vận hành Kho Xa xỉ phẩm
    p_sec9, anchor_end = add_p_after(anchor_end, sec9.SEC9_RISK_MANAGEMENT_TEXT,
                                     font_size=9.5, color_rgb=C_SLATE, space_before=16, space_after=8)
    
    p_tbl_rr_title, anchor_end = add_p_after(anchor_end, 
        "\nBẢNG MA TRẬN 10 RỦI RO VẬN HÀNH TRỌNG YẾU VÀ GIẢI PHÁP CHỐT CHẶN KỸ THUẬT (ISO 31000):",
        bold=True, font_size=10, color_rgb=C_NAVY, space_before=8, space_after=4)
    
    tbl_rr, anchor_end = add_table_after(anchor_end, len(sec9.SEC9_RISK_MATRIX_DATA) + 1, len(sec9.SEC9_RISK_MATRIX_HEADERS))
    for c_idx, h in enumerate(sec9.SEC9_RISK_MATRIX_HEADERS):
        tbl_rr.rows[0].cells[c_idx].text = h
    format_row(tbl_rr.rows[0], HEX_NAVY, is_header=True, font_size=8)
    
    for r_idx, row_vals in enumerate(sec9.SEC9_RISK_MATRIX_DATA):
        row = tbl_rr.rows[r_idx + 1]
        for c_idx, val in enumerate(row_vals):
            row.cells[c_idx].text = val
        bg = HEX_WHITE if r_idx % 2 == 0 else HEX_ALT
        format_row(row, bg, is_header=False, font_size=7.5)
        row.cells[0].paragraphs[0].runs[0].font.bold = True
        row.cells[0].paragraphs[0].alignment = WD_ALIGN_PARAGRAPH.CENTER

    # 3.9. Chèn Mục 10: Kiến trúc Bảo mật & Nhật ký Kiểm toán
    p_sec10, anchor_end = add_p_after(anchor_end, sec9.SEC10_SECURITY_AND_COMPLIANCE,
                                      font_size=9.5, color_rgb=C_SLATE, space_before=16, space_after=8)

    # 3.10. Chèn Mục 11: Danh mục 15 Mã Ngoại lệ Kỹ thuật & Xử lý Lỗi Toàn hệ thống
    p_sec11, anchor_end = add_p_after(anchor_end, sec9.SEC11_EXCEPTION_HANDLING_TEXT,
                                      font_size=9.5, color_rgb=C_SLATE, space_before=16, space_after=8)
    
    p_tbl_err_title, anchor_end = add_p_after(anchor_end, 
        "\nBẢNG QUY CHUẨN 15 MÃ NGOẠI LỆ KỸ THUẬT VÀ PHƯƠNG ÁN XỬ LÝ LỖI TOÀN DIỆN:",
        bold=True, font_size=10, color_rgb=C_NAVY, space_before=8, space_after=4)
        
    tbl_err, anchor_end = add_table_after(anchor_end, len(sec9.SEC11_ERROR_TABLE_DATA) + 1, len(sec9.SEC11_ERROR_TABLE_HEADERS))
    for c_idx, h in enumerate(sec9.SEC11_ERROR_TABLE_HEADERS):
        tbl_err.rows[0].cells[c_idx].text = h
    format_row(tbl_err.rows[0], HEX_NAVY, is_header=True, font_size=8)
    
    for r_idx, row_vals in enumerate(sec9.SEC11_ERROR_TABLE_DATA):
        row = tbl_err.rows[r_idx + 1]
        for c_idx, val in enumerate(row_vals):
            row.cells[c_idx].text = val
        bg = HEX_WHITE if r_idx % 2 == 0 else HEX_ALT
        format_row(row, bg, is_header=False, font_size=7.5)
        row.cells[0].paragraphs[0].runs[0].font.bold = True
        row.cells[0].paragraphs[0].alignment = WD_ALIGN_PARAGRAPH.CENTER
        row.cells[1].paragraphs[0].runs[0].font.name = "Consolas"

    # 3.11. Chèn Mục 12: Lộ trình Nâng cấp Tương lai & Bản Cam kết Học thuật
    p_sec12, anchor_end = add_p_after(anchor_end, sec9.SEC12_ROADMAP_AND_DECLARATION,
                                      font_size=9.5, color_rgb=C_SLATE, space_before=16, space_after=8)

    # =============================================================
    # BƯỚC 4: LƯU FILE WORD CHÍNH THỨC
    # =============================================================
    print(f"Đang lưu file báo cáo Master tại: {output_path}")
    doc.save(output_path)
    print("SUCCESS: Đã tạo và lưu thành công file Báo cáo Master 95-100 trang!")

if __name__ == "__main__":
    build_master_report()
