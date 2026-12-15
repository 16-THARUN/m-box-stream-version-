package com.mbox.stream.util

import android.util.Log
import com.mbox.stream.BuildConfig

object MLog {
    @JvmStatic
    fun d(tag: String, msg: String, tr: Throwable? = null) {
        if (BuildConfig.DEBUG) {
            if (tr != null) Log.d(tag, msg, tr) else Log.d(tag, msg)
        }
    }

    @JvmStatic
    fun i(tag: String, msg: String, tr: Throwable? = null) {
        if (BuildConfig.DEBUG) {
            if (tr != null) Log.i(tag, msg, tr) else Log.i(tag, msg)
        }
    }

    @JvmStatic
    fun w(tag: String, msg: String, tr: Throwable? = null) {
        if (tr != null) Log.w(tag, msg, tr) else Log.w(tag, msg)
    }

    @JvmStatic
    fun e(tag: String, msg: String, tr: Throwable? = null) {
        if (tr != null) Log.e(tag, msg, tr) else Log.e(tag, msg)
    }
}
