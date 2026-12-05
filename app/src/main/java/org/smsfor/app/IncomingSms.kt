package org.smsfor.app

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Telephony
import android.telephony.SmsManager
import java.util.UUID

class IncomingSms : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val p = Store.prefs(c)
        if (!p.getBoolean("enabled",false)) return
        val parts = Telephony.Sms.Intents.getMessagesFromIntent(intent)
        val sender = parts.firstOrNull()?.originatingAddress ?: return
        if (!sender.any { it.isLetter() }) return
        val body = parts.joinToString("") { it.messageBody.orEmpty() }
        // Fail closed: only clearly informational messages are eligible.
        val sensitive = Regex("(?iu)(код|парол|пин|подтвержд|авторизац|вход|секрет|otp|passcode|password|verif|sign.?in|log.?in|security|pin|token|\\b[0-9]{4,8}\\b)")
        if (sensitive.containsMatchIn(body) || sensitive.containsMatchIn(sender)) {
            Store.log(c,"Пропущено: возможные секретные данные ($sender)")
            return
        }
        val informational = Regex("(?iu)(достав|заказ|посылк|уведомлен|расписан|delivery|shipment|order|appointment)")
        if (!informational.containsMatchIn(body)) {
            Store.log(c,"Пропущено: тип сообщения не распознан ($sender)")
            return
        }
        val matching = Store.rules(c).filter { r ->
            r.enabled && r.sender.isNotBlank() && (if (r.contains) sender.contains(r.sender,true) else sender.equals(r.sender,true)) &&
                (r.text.isBlank() || body.contains(r.text,true))
        }.distinctBy { it.phone }
        if (matching.isEmpty()) return
        val key = java.security.MessageDigest.getInstance("SHA-256").digest((sender + "|" + parts.first().timestampMillis + "|" + body).toByteArray()).joinToString("") { "%02x".format(it) }
        if (p.getString("lastMessage","") == key) return
        p.edit().putString("lastMessage",key).apply()
        matching.forEach { r -> send(c,r.phone,"[$sender] $body",sender) }
    }
    companion object {
        fun send(c: Context, phone: String, body: String, source: String) {
            if (c.checkSelfPermission(Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED ||
                (Build.VERSION.SDK_INT >= 33 && c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) ||
                !c.getSystemService(NotificationManager::class.java).areNotificationsEnabled()) {
                Store.log(c,"Нет разрешения SMS или уведомлений"); return
            }
            try {
                val nm = c.getSystemService(NotificationManager::class.java)
                nm.createNotificationChannel(NotificationChannel("forward","Переадресация SMS",NotificationManager.IMPORTANCE_DEFAULT))
                if (nm.getNotificationChannel("forward").importance == NotificationManager.IMPORTANCE_NONE) {
                    Store.log(c,"Уведомления переадресации отключены"); return
                }
                val open = PendingIntent.getActivity(c,0,Intent(c,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                nm.notify(100,Notification.Builder(c,"forward").setSmallIcon(android.R.drawable.ic_dialog_email).setContentTitle("SMSFOR: отправка SMS").setContentText("От $source на $phone").setContentIntent(open).setAutoCancel(true).build())
                val sim = Store.prefs(c).getInt("sim",-1)
                val manager = if (sim < 0) SmsManager.getDefault() else SmsManager.getSmsManagerForSubscriptionId(sim)
                val chunks = manager.divideMessage(body)
                val sent = ArrayList<PendingIntent>()
                for (i in chunks.indices) {
                    val result = Intent(c,SendResult::class.java).setAction("org.smsfor.app.SENT."+UUID.randomUUID()).putExtra("source",source).putExtra("part",i+1).putExtra("total",chunks.size)
                    sent.add(PendingIntent.getBroadcast(c,0,result,PendingIntent.FLAG_IMMUTABLE))
                }
                manager.sendMultipartTextMessage(phone,null,chunks,sent,null)
                Store.log(c,"Передано оператору: $source → $phone")
            } catch (e: Exception) { Store.log(c,"Ошибка отправки: "+e.javaClass.simpleName) }
        }
    }
}

class SendResult : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val part = i.getIntExtra("part",1)
        val total = i.getIntExtra("total",1)
        val source = i.getStringExtra("source").orEmpty()
        Store.log(c,if (resultCode == Activity.RESULT_OK) "Отправлено: $source ($part/$total)" else "Ошибка SMS: $source ($part/$total), код $resultCode")
    }
}
