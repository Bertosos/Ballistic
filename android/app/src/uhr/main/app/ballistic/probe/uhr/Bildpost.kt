package app.ballistic.probe.uhr

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.graphics.Bitmap
import app.ballistic.probe.R
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * Bringt das Kamerabild auf die Uhr, als gewöhnliche Benachrichtigung mit Bild: Garmin Connect zeigt sie wie jede andere auf der Uhr, bei der
 * fēnix 7 seit 2023 samt Bild. Der Weg über die Uhr-App ginge nur Bildpunkt für Bildpunkt, denn fertige Bilder nimmt sie nicht an.
 */
internal object Bildpost {
    private const val KANAL = "uhrbild"
    private var letzte = 0

    private fun melder(ctx: Context) = ctx.getSystemService(NotificationManager::class.java)

    /** Ohne Ton, aber nicht „lautlos“ eingestuft: Solche reicht womöglich nicht jedes Handy an die Uhr weiter. */
    private fun kanal(ctx: Context) = melder(ctx).run {
        createNotificationChannel(NotificationChannel(KANAL, "Kamerabild für die Uhr", NotificationManager.IMPORTANCE_DEFAULT).apply { setSound(null, null); enableVibration(false) })
        getNotificationChannel(KANAL)
    }

    fun darf(ctx: Context) = melder(ctx).areNotificationsEnabled() && kanal(ctx).importance != NotificationManager.IMPORTANCE_NONE

    /**
     * bild null: Es gab keins. Auch das muss an der Uhr ankommen, sonst wartet man vergeblich.
     *
     * Jedes Bild ist eine neue Benachrichtigung mit eigener Nummer und Uhrzeit. Bis uhr6 wurde die vorige zurückgenommen und unter derselben
     * Nummer gleich wieder geschickt; an der Uhr des Nutzers erschien dann nur das erste Bild (31.12.2026).
     */
    @Synchronized
    fun schicke(ctx: Context, bild: Bitmap?) {
        kanal(ctx)
        letzte = maxOf(letzte + 1, (System.currentTimeMillis() / 1000).toInt()) // auch nach einem Neustart der App eine andere
        val b = Notification.Builder(ctx, KANAL).setSmallIcon(R.drawable.sym_kamera).setContentTitle("Kamerabild ${LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"))}")
            .setGroup("$KANAL$letzte").setAutoCancel(true).setTimeoutAfter(15 * 60_000L)
        if (bild == null) b.setContentText("Ging nicht. Schau am Handy nach.")
        else b.setContentText("So sieht die Kamera den Platz").setLargeIcon(bild).setStyle(Notification.BigPictureStyle().bigPicture(bild).bigLargeIcon(null as Bitmap?))
        melder(ctx).notify(letzte, b.build())
        // Das vorige bleibt noch stehen: Eins zurückzunehmen, während das nächste kommt, könnte die Uhr durcheinanderbringen
        melder(ctx).activeNotifications.filter { it.notification.channelId == KANAL && it.id != letzte }.sortedBy { it.id }.dropLast(1).forEach { melder(ctx).cancel(it.id) }
    }
}
