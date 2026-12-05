package com.duwongsoftware.nyanime.ext.animeav1

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** No hace nada: solo existe para que NyAnime reconozca este APK como extensión. */
class Marcador : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {}
}
