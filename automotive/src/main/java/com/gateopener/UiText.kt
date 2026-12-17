package com.gateopener

import android.content.Context
import androidx.annotation.StringRes

/** Resolve a message and any nested labels using the phone or car display context. */
class UiText(@StringRes val id: Int, vararg val args: Any) {
    fun resolve(context: Context): String {
        if (args.isEmpty()) return context.getString(id)
        val values = args.map { if (it is UiText) it.resolve(context) else it }
        return context.getString(id, *values.toTypedArray())
    }
}
