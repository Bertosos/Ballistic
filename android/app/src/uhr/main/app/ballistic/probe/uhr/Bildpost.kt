package app.ballistic.probe.uhr

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.graphics.Bitmap
import app.ballistic.probe.R

/**
 * Bringt das Kamerabild auf die Uhr, als gewöhnliche Benachrichtigung mit Bild: Garmin Connect zeigt sie wie jede andere auf der Uhr, bei der
 * fēnix 7 seit 2023 samt Bild. Der Weg über die Uhr-App ginge nur Bildpunkt für Bildpunkt, denn fertige Bilder nimmt sie nicht an.
 */
internal object Bildpost {
    private const val KANAL = "uhrbild"
    private const val NR = 71

    private fun melder(ctx: Context) = ctx.getSystemService(NotificationManager::class.java)

    /** Ohne Ton, aber nicht „lautlos“ eingestuft: Solche reicht womöglich nicht jedes Handy an die Uhr weiter. */
    private fun kanal(ctx: Context) = melder(ctx).run {
        createNotificationChannel(NotificationChannel(KANAL, "Kamerabild für die Uhr", NotificationManager.IMPORTANCE_DEFAULT).apply { setSound(null, null); enableVibration(false) })
        getNotificationChannel(KANAL)
    }

    fun darf(ctx: Context) = melder(ctx).areNotificationsEnabled() && kanal(ctx).importance != NotificationManager.IMPORTANCE_NONE

    /** bild null: Es gab keins. Auch das muss an der Uhr ankommen, sonst wartet man vergeblich. */
    fun schicke(ctx: Context, bild: Bitmap?) {
        kanal(ctx)
        val b = Notification.Builder(ctx, KANAL).setSmallIcon(R.drawable.sym_kamera).setContentTitle("Kamerabild").setAutoCancel(true).setTimeoutAfter(15 * 60_000L)
        if (bild == null) b.setContentText("Ging nicht. Schau am Handy nach.")
        else b.setContentText("So sieht die Kamera den Platz").setLargeIcon(bild).setStyle(Notification.BigPictureStyle().bigPicture(bild).bigLargeIcon(null as Bitmap?))
        melder(ctx).cancel(NR) // sonst ändert sich nur die vorige, und die Uhr meldet sich vielleicht nicht noch einmal
        melder(ctx).notify(NR, b.build())
    }
}
