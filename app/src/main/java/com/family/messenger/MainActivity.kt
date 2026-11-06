package com.family.messenger

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private val FamilyGreen = Color(0xFF167C63)
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); setContent { MaterialTheme(colorScheme = lightColorScheme(primary = FamilyGreen)) { FamilyApp() } } }
}
private enum class Tab(val title: String) { FRIENDS("الأصدقاء"), CHATS("المحادثات"), CALLS("المكالمات"), UPDATES("التحديثات"), SETTINGS("الإعدادات") }
@Composable private fun FamilyApp() {
    var selected by remember { mutableStateOf(Tab.FRIENDS) }
    var username by remember { mutableStateOf("") }
    var submitted by remember { mutableStateOf(false) }
    Scaffold(topBar = { CenterAlignedTopAppBar(title = { Text("Family ❤️", fontWeight = FontWeight.Bold) }) }, bottomBar = {
        NavigationBar { Tab.entries.forEach { tab -> NavigationBarItem(selected == tab, { selected = tab }, icon = { Icon(when(tab) { Tab.FRIENDS -> Icons.Default.Group; Tab.CHATS -> Icons.Default.Chat; Tab.CALLS -> Icons.Default.Call; Tab.UPDATES -> Icons.Default.SystemUpdate; Tab.SETTINGS -> Icons.Default.Settings }, tab.title) }, label = { Text(tab.title) }) } }
    }) { padding -> Column(Modifier.fillMaxSize().padding(padding).padding(18.dp)) {
        when(selected) {
            Tab.FRIENDS -> { Text("أهلًا بك في Family", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold); Text("مساحة خاصة تجمع أفراد الأسرة", color = MaterialTheme.colorScheme.onSurfaceVariant); Spacer(Modifier.height(24.dp)); Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { Text("الانضمام إلى الأسرة", style = MaterialTheme.typography.titleMedium); OutlinedTextField(username, { username = it; submitted = false }, label = { Text("اسم المستخدم") }, singleLine = true, modifier = Modifier.fillMaxWidth()); Button({ submitted = true }, enabled = username.trim().isNotEmpty(), modifier = Modifier.fillMaxWidth()) { Text("إرسال طلب التفعيل") }; if(submitted) Text("تم إدخال الطلب محليًا فقط؛ يلزم ربط خدمة التفعيل بالخادم.", color = MaterialTheme.colorScheme.error) } }; Spacer(Modifier.height(18.dp)); Text("أفراد الأسرة", style = MaterialTheme.typography.titleLarge); Text("ستظهر الحسابات المعتمدة هنا بعد ربط قاعدة البيانات.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Tab.CHATS -> EmptyState("المحادثات", "يلزم ربط خدمة الرسائل الفورية لإرسال واستقبال الرسائل.")
            Tab.CALLS -> EmptyState("المكالمات", "يلزم إعداد خدمة الاتصال الصوتي والمرئي.")
            Tab.UPDATES -> EmptyState("تحديثات Family", "الإصدار الحالي 1.0.0\nستظهر الإصدارات المنشورة على GitHub بعد إعداد قناة التحديث والتحقق من التوقيع.")
            Tab.SETTINGS -> EmptyState("الإعدادات", "إعدادات الحساب والإشعارات والخصوصية.")
        }
    } }
}
@Composable private fun EmptyState(title: String, description: String) { Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) { Box(Modifier.size(76.dp).clip(CircleShape).background(FamilyGreen.copy(alpha=.12f)), contentAlignment = Alignment.Center) { Text("❤️", style = MaterialTheme.typography.headlineMedium) }; Spacer(Modifier.height(16.dp)); Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold); Spacer(Modifier.height(8.dp)); Text(description, color = MaterialTheme.colorScheme.onSurfaceVariant) } }
