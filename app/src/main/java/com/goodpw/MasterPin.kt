package com.goodpw

internal object MasterPin {
    fun isValid(value: String): Boolean =
        value.length == 6 && value.all { it in '0'..'9' }

    fun isValid(value: CharArray): Boolean =
        value.size == 6 && value.all { it in '0'..'9' }
}
