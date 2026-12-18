package com.scooter1084.texts.alerts

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process

/**
 * How the Scooter Texts watch app hands over new texts. Only an app signed with Scooter Alerts' own key gets an
 * answer, so no other app can put cards here. Nothing is stored: each card goes straight to the watch's notifications.
 */
class CardsProvider : ContentProvider() {
    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val context = context ?: return null
        if (!fromScooterTexts(context)) return null
        val identity = Binder.clearCallingIdentity()
        try {
            val ok = when (method) {
                Cards.METHOD_CAN_SHOW -> Cards.canShow(context)
                Cards.METHOD_SHOW -> extras != null && Cards.show(context, extras)
                Cards.METHOD_CANCEL -> {
                    if (extras != null) Cards.cancel(context, extras.getInt(Cards.KEY_ID), extras.getLong(Cards.KEY_UP_TO))
                    true
                }
                Cards.METHOD_CANCEL_NOW -> {
                    if (extras != null) Cards.cancelNow(context, extras.getInt(Cards.KEY_ID))
                    true
                }
                else -> return null
            }
            return Bundle().apply { putBoolean(Cards.KEY_OK, ok) }
        } finally {
            Binder.restoreCallingIdentity(identity)
        }
    }

    private fun fromScooterTexts(context: Context): Boolean {
        val caller = Binder.getCallingUid()
        return caller == Process.myUid() ||
            context.packageManager.checkSignatures(caller, Process.myUid()) == PackageManager.SIGNATURE_MATCH
    }

    // Nothing to look up or keep.
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}
