package com.goodpw

import android.graphics.Rect
import android.text.method.TransformationMethod
import android.view.View

internal class AsteriskPasswordTransformationMethod : TransformationMethod {
    override fun getTransformation(source: CharSequence, view: View): CharSequence =
        MaskedText(source)

    override fun onFocusChanged(
        view: View?,
        sourceText: CharSequence?,
        focused: Boolean,
        direction: Int,
        previouslyFocusedRect: Rect?
    ) = Unit

    private class MaskedText(private val source: CharSequence) : CharSequence {
        override val length: Int
            get() = source.length

        override fun get(index: Int): Char =
            if (source[index] == '\n') '\n' else '*'

        override fun subSequence(startIndex: Int, endIndex: Int): CharSequence =
            buildString(endIndex - startIndex) {
                for (index in startIndex until endIndex) append(get(index))
            }

        override fun toString(): String = "*".repeat(length)
    }
}
