package org.smsfor.app

import android.Manifest
import android.app.*
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Build
import android.telephony.SubscriptionManager
import android.view.View
import android.view.WindowInsets
import android.os.PowerManager
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.*

class MainActivity : Activity() {
    private lateinit var layout: LinearLayout
    private val p get() = Store.prefs(this)
    private fun permissions() = mutableListOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.SEND_SMS, Manifest.permission.READ_PHONE_STATE).apply { if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS) }.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
    override fun onCreate(state: Bundle?) { super.onCreate(state); render() }
    override fun onResume() { super.onResume(); render() }
    override fun onRequestPermissionsResult(r:Int, a:Array<String>, g:IntArray) { super.onRequestPermissionsResult(r,a,g); render() }
    private fun label(s:String, size:Float=16f) { layout.addView(TextView(this).apply { text=s; textSize=size; setPadding(0,12,0,8) }) }
    private fun button(s:String, action:()->Unit) { layout.addView(Button(this).apply { text=s; setOnClickListener { action() } }) }
    private fun render() {
        layout = LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(32,24,32,32) }
        val scroll = ScrollView(this).apply { addView(layout) }
        if (Build.VERSION.SDK_INT >= 35) {
            scroll.setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(bars.left,bars.top,bars.right,bars.bottom)
                insets
            }
        }
        window.decorView.systemUiVisibility = window.decorView.systemUiVisibility or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        setContentView(scroll)
        label("SMSFOR 1.2",28f)
        label("SMS пересылаются по вашим правилам. Не пересылайте конфиденциальные сообщения и коды доступа. SMS оплачиваются по тарифу оператора.")
        if (permissions().isNotEmpty()) button("Выдать разрешения") { requestPermissions(permissions().toTypedArray(),10) }
        layout.addView(Switch(this).apply {
            text="Переадресация включена"; isChecked=p.getBoolean("enabled",false)
            setOnCheckedChangeListener { _, checked ->
                if (checked && permissions().isNotEmpty()) { isChecked=false; requestPermissions(permissions().toTypedArray(),10) }
                else if (checked) {
                    AlertDialog.Builder(this@MainActivity).setTitle("Включить переадресацию?").setMessage("Сообщения будут отправляться на номера из ваших правил. Убедитесь, что вы владеете сообщениями и получатели согласны.").setPositiveButton("Включить") { _,_-> p.edit().putBoolean("enabled",true).apply(); render() }.setNegativeButton("Отмена") { _,_-> render() }.setOnCancelListener { render() }.show()
                } else p.edit().putBoolean("enabled",false).apply()
            }
        })
        button("SIM для отправки") { chooseSim() }
        button("Фоновая работа / диагностика") { backgroundInfo() }
        label("Правила",22f)
        val rules = Store.rules(this)
        if (rules.isEmpty()) label("Нет правил")
        rules.forEachIndexed { idx,r ->
            layout.addView(Switch(this).apply {
                text=r.sender+" → "+r.phone; isChecked=r.enabled
                setOnCheckedChangeListener { _, checked -> val updated=Store.rules(this@MainActivity).toMutableList(); updated[idx]=r.copy(enabled=checked); Store.save(this@MainActivity,updated) }
            })
            label((if(r.contains) "Содержит" else "Точное совпадение") + if(r.text.isBlank()) "" else " · Текст: "+r.text)
            button("Изменить правило") { editRule(idx) }
        }
        button("+ Добавить правило") { editRule(-1) }
        label("Журнал",22f)
        button("Обновить журнал") { render() }
        button("Очистить журнал") { p.edit().remove("log").apply(); render() }
        label(p.getString("log","Событий пока нет").orEmpty(),14f)
    }
    private fun backgroundInfo() {
        val pm = getSystemService(PowerManager::class.java)
        val am = getSystemService(ActivityManager::class.java)
        val nm = getSystemService(NotificationManager::class.java)
        val battery = if (pm.isIgnoringBatteryOptimizations(packageName)) "без оптимизации Android" else "оптимизация Android включена"
        val restricted = if (am.isBackgroundRestricted) "ограничена" else "не ограничена по данным Android"
        val notifications = if (nm.areNotificationsEnabled()) "разрешены" else "отключены"
        val report = "Батарея: $battery\nФоновая работа: $restricted\nУведомления: $notifications\n\nНа Xiaomi: откройте настройки приложения, разрешите фоновый автозапуск, выберите «Нет ограничений» для батареи. Эти настройки HyperOS не всегда отражаются в диагностике Android. После блокировки отправьте обычное тестовое информационное SMS и проверьте журнал. Если записи о получении нет, система не доставила событие приложению. Не используйте принудительную остановку."
        AlertDialog.Builder(this).setTitle("Диагностика").setMessage(report)
            .setPositiveButton("Настройки приложения") { _,_ -> startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+packageName))) }
            .setNegativeButton("Закрыть",null).show()
    }
    private fun chooseSim() {
        try {
            val subs = getSystemService(SubscriptionManager::class.java).activeSubscriptionInfoList.orEmpty()
            val names = arrayOf("SIM по умолчанию") + subs.map { "SIM "+(it.simSlotIndex+1)+" — "+it.displayName }.toTypedArray()
            val ids = listOf(-1)+subs.map { it.subscriptionId }
            AlertDialog.Builder(this).setTitle("SIM для отправки").setSingleChoiceItems(names,ids.indexOf(p.getInt("sim",-1))) { d,i -> p.edit().putInt("sim",ids[i]).apply(); d.dismiss(); render() }.setNegativeButton("Отмена",null).show()
        } catch (e: Exception) { Toast.makeText(this,"Разрешите доступ к телефону",Toast.LENGTH_LONG).show() }
    }
    private fun editRule(index:Int) {
        val rules=Store.rules(this).toMutableList()
        val old=rules.getOrNull(index)
        val panel=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(32,8,32,8) }
        fun field(h:String,v:String):EditText = EditText(this).apply { hint=h; setText(v); setSingleLine(true); panel.addView(this) }
        val sender=field("Буквенный отправитель",old?.sender.orEmpty())
        val filter=field("Текст (необязательно)",old?.text.orEmpty())
        val phone=field("Номер +7...",old?.phone.orEmpty()).apply { inputType=android.text.InputType.TYPE_CLASS_PHONE }
        val contains=CheckBox(this).apply { text="Имя содержит строку (иначе точно)"; isChecked=old?.contains?:false; panel.addView(this) }
        val builder=AlertDialog.Builder(this).setTitle("Правило").setView(panel).setPositiveButton("Сохранить",null).setNegativeButton("Отмена",null)
        if(old!=null) builder.setNeutralButton("Удалить") { _,_-> rules.removeAt(index); Store.save(this,rules); render() }
        val dialog=builder.create()
        dialog.setOnShowListener { dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val s=sender.text.toString().trim()
            val n=phone.text.toString().replace(Regex("[ ()-]"),"")
            if(!s.any { it.isLetter() }) { sender.error="Укажите буквенное имя"; return@setOnClickListener }
            if(!n.matches(Regex("\\+[1-9][0-9]{7,14}"))) { phone.error="Номер в международном формате"; return@setOnClickListener }
            val rule=Rule(s,filter.text.toString().trim(),n,contains.isChecked,old?.enabled?:true)
            if(index<0) rules.add(rule) else rules[index]=rule
            Store.save(this,rules); dialog.dismiss(); render()
        } }
        dialog.show()
    }
}
