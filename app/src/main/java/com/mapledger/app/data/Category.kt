package com.mapledger.app.data

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector

/** Ledger categories styled with cohesive low-saturation Morandi stationery stamp inks. */
enum class Category(val label: String, val color: Color, val icon: ImageVector) {
    FOOD("餐饮", Color(0xFFD67A56), Icons.Rounded.Restaurant),
    FUN("娱乐", Color(0xFF8C7AA9), Icons.Rounded.Movie),
    SHOPPING("购物", Color(0xFFC98253), Icons.Rounded.ShoppingBag),
    TRANSPORT("交通", Color(0xFF5A849C), Icons.Rounded.DirectionsSubway),
    HOTEL("住宿", Color(0xFF8C6D56), Icons.Rounded.Hotel),
    HEALTH("医疗", Color(0xFF5A967E), Icons.Rounded.LocalHospital),
    LIFE("生活", Color(0xFF7D8B6F), Icons.Rounded.LocalLaundryService),
    EDU("教育", Color(0xFF5C6E91), Icons.AutoMirrored.Rounded.MenuBook),
    OTHER("其他", Color(0xFF948E84), Icons.Rounded.Place);

    companion object {
        fun of(name: String?): Category = entries.firstOrNull { it.name == name } ?: OTHER
    }
}
