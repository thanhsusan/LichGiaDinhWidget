package com.lichgiadinh.widget.core

/**
 * Danh sách Ngày đặc biệt (giỗ + sinh nhật) nạp sẵn lần đầu.
 * - Giỗ: lưu theo ÂM lịch (lặp lại mỗi năm).
 * - Sinh nhật: lưu theo DƯƠNG lịch.
 */
object SpecialDaysSeed {

    const val SEED_YEAR = 2026

    fun build(): List<MemorialEvent> {
        fun gio(id: String, name: String, d: Int, m: Int) = MemorialEvent(
            id = id, name = name, day = d, month = m,
            isLunar = true, category = EventCategory.GIO
        )

        // Chỉ biết ngày dương của năm 2026 -> quy đổi sang âm lịch để lặp lại hằng năm
        fun gioFromSolar(id: String, name: String, d: Int, m: Int): MemorialEvent {
            val l = LunarCalendar.convertSolar2Lunar(d, m, SEED_YEAR)
            return gio(id, name, l.day, l.month)
        }

        fun sn(id: String, name: String, d: Int, m: Int) = MemorialEvent(
            id = id, name = name, day = d, month = m,
            isLunar = false, category = EventCategory.SINH_NHAT
        )

        return listOf(
            gio("seed-gio-ongconoi", "Giỗ Ông Cố Nội", 20, 5),
            gio("seed-gio-ongnoi", "Giỗ Ông Nội", 25, 4),
            gio("seed-gio-baconoi", "Giỗ Bà Cố Nội", 28, 4),
            gioFromSolar("seed-gio-co", "Giỗ Cố", 11, 4),
            gioFromSolar("seed-gio-bano", "Giỗ Bà Nội", 16, 4),
            gio("seed-gio-phai", "Giỗ Phái", 24, 1),
            gio("seed-gio-cautu", "Giỗ Cậu Tư Tây Nam", 10, 1),

            sn("seed-sn-kimhuong", "Kim Hương", 7, 3),
            sn("seed-sn-kimthoa", "Kim Thoa", 17, 5),
            sn("seed-sn-vantuan", "Văn Tuấn", 30, 7),
            sn("seed-sn-theduong", "Thế Dương", 11, 9),
            sn("seed-sn-trithanh", "Trí Thành", 22, 9),
            sn("seed-sn-kimphuong", "Kim Phương", 6, 11),
            sn("seed-sn-bathoa", "Ba Thoa", 22, 7)
        )
    }
}
