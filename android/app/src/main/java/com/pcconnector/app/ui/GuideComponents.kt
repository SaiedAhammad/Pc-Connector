package com.pcconnector.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pcconnector.app.R
import com.pcconnector.app.core.CreatorAttribution

data class GuideSection(
    val key: String,
    val titleBn: String,
    val titleEn: String,
    val stepsBn: List<String>,
    val stepsEn: List<String>
)

object AppGuides {
    val allSections: List<GuideSection> = listOf(
        GuideSection(
            key = "connect",
            titleBn = "কানেক্ট করার নিয়ম",
            titleEn = "How to Connect",
            stepsBn = listOf(
                "১. ফোন আর ল্যাপটপ একই Wi-Fi, মোবাইল হটস্পট বা USB Tethering-এ যুক্ত রাখুন।",
                "২. ল্যাপটপে PC Connector অ্যাপটি চালু করুন — সেখানে QR কোড ও ৬ সংখ্যার PIN দেখাবে।",
                "৩. ফোনে ‘QR কোড স্ক্যান করে কানেক্ট করুন’ বাটনে চাপ দিয়ে স্ক্যান করুন — এতে IP ও MAC ঠিকানা অটো-সেভ হয়ে যাবে।",
                "৪. অথবা নিচে ল্যাপটপের নাম দেখালে ‘কানেক্ট’ চাপুন, কিংবা ল্যাপটপের IP নম্বর লিখে কানেক্ট করুন।",
                "৫. হটস্পট ডিস্টার্ব না হতে: ফোনের Hotspot auto-off বন্ধ রাখুন এবং ল্যাপটপের Device Manager → Wi-Fi অ্যাডাপ্টার → Power Management-এ ‘Allow the computer to turn off this device’ আনচেক করে দিন।"
            ),
            stepsEn = listOf(
                "1. Keep your phone and laptop on the same Wi-Fi, phone hotspot, or USB Tethering.",
                "2. Open PC Connector on Windows to view the QR code and 6-digit PIN.",
                "3. Tap 'Scan QR Code to Connect' for instant pairing (saves both IP and MAC automatically).",
                "4. Or pick your discovered PC from the list, or enter its IP manually.",
                "5. For stable hotspot use: disable phone hotspot auto-off, and uncheck 'Allow the computer to turn off this device' under Windows Device Manager → Wi-Fi → Power Management."
            )
        ),
        GuideSection(
            key = "fingerprint_wake",
            titleBn = "ফিঙ্গারপ্রিন্ট Wake ও লক খোলার নিয়ম",
            titleEn = "Fingerprint Wake & Unlock Guide",
            stepsBn = listOf(
                "১. QR স্ক্যান বা একবার কানেক্ট করলে ল্যাপটপের MAC ঠিকানা অটো-সেভ হয় (প্রয়োজনে Saved PC কার্ডের ‘MAC যোগ / বদল’ বাটনে নিজেও দিতে পারবেন; CMD-তে getmac লিখে দেখা যায়)।",
                "২. ল্যাপটপ স্লিপ বা অফ থাকলে Saved PC কার্ডের ‘ফিঙ্গারপ্রিন্ট চালু / Wake’ বাটনে ট্যাপ করে ফিঙ্গারপ্রিন্ট দিন — Wake-on-LAN সিগন্যাল ল্যাপটপ চালু/জাগিয়ে দেবে এবং চালু হলেই অটো-কানেক্ট হবে।",
                "৩. এজন্য ল্যাপটপের BIOS/UEFI এবং Network Adapter-এ Wake-on-LAN (Magic Packet) চালু থাকতে হবে।",
                "৪. কানেক্ট থাকা অবস্থায় Remote Power Controls থেকে ‘ফিঙ্গারপ্রিন্ট Wake’ (স্লিপিং স্ক্রিন জাগাতে) ও ‘লক করুন’ ব্যবহার করা যাবে।",
                "৫. স্লিপ থেকে সরাসরি ডেস্কটপ খুলতে: Windows Settings → Accounts → Sign-in options → ‘If you've been away, when should Windows require you to sign in again?’ → Never করে দিন।",
                "৬. পাসওয়ার্ড/PIN রেখেও Win+L লক স্ক্রিন ফোন ফিঙ্গারপ্রিন্ট দিয়ে খুলতে চাইলে ল্যাপটপে আলাদাভাবে PC Bio Unlock বা Remote Fingerprint Unlock ইনস্টল করুন (Windows নিরাপত্তার কারণে সাধারণ অ্যাপ Win+L খুলতে পারে না)।",
                "৭. অ্যাকাউন্ট ব্লক হলে কেউ নিজে থেকে খুলতে পারবে না — ব্লক স্ক্রিনে থাকা লিংকে অ্যাডমিনের সাথে যোগাযোগ করুন।"
            ),
            stepsEn = listOf(
                "1. Pairing once auto-saves your laptop's MAC address (or tap 'Add/Edit MAC' on the Saved PC card; run 'getmac' in Windows CMD to check it).",
                "2. While the laptop sleeps or is shut down, tap 'Fingerprint Wake PC' on the Saved PC card and scan your fingerprint to send a Wake-on-LAN magic packet and auto-reconnect once awake.",
                "3. Enable Wake-on-LAN (Magic Packet) in your laptop's BIOS/UEFI and Network Adapter properties.",
                "4. While connected, use 'Fingerprint Wake' (wake screen) and 'Lock PC' inside Remote Power Controls.",
                "5. To open straight to desktop after sleep: Windows Settings → Accounts → Sign-in options → set 'If you've been away...' to Never.",
                "6. To unlock a password/PIN Win+L screen using your phone fingerprint, install a tested Credential Provider app such as PC Bio Unlock or Remote Fingerprint Unlock alongside PC Connector.",
                "7. If your app access is blocked, contact the admin via the links shown on the blocked screen."
            )
        ),
        GuideSection(
            key = "input",
            titleBn = "মাউস প্যাড ও গ্রাফিক্স ট্যাবলেট",
            titleEn = "Mouse Pad & Graphics Tablet",
            stepsBn = listOf(
                "১. উপরের সুইচ দিয়ে ‘মাউস প্যাড’ বা ‘গ্রাফিক্স ট্যাব’ বেছে নিতে পারবেন।",
                "২. মাউস প্যাডে ১ আঙুল দিয়ে কার্সর নাড়ান ও ট্যাপ করে লেফট ক্লিক করুন।",
                "৩. ২ আঙুল দিয়ে স্ক্রল করুন এবং ২ আঙুলে ট্যাপ করলে রাইট ক্লিক হবে।",
                "৪. ৩ আঙুলে উপরে টানলে Task View আর নিচে টানলে Desktop দেখাবে।",
                "৫. মাঝের বক্সে বাংলা বা ইংরেজি লিখে ‘পাঠান’ চাপলে ল্যাপটপে সরাসরি টাইপ হবে।",
                "৬. ‘গ্রাফিক্স ট্যাব’ অপশনে বড় ক্যানভাসে আঙুল/স্টাইলাস দিয়ে আঁকলে সরাসরি PC-তে Paint/Photoshop/Krita-তে আঁকা হবে (Undo/Redo বাটনও আছে)।"
            ),
            stepsEn = listOf(
                "1. Switch between 'Mouse Pad' and 'Graphics Tablet' at the top.",
                "2. Use 1 finger to move the cursor and tap for left click.",
                "3. Use 2 fingers to scroll, or 2-finger tap for right click.",
                "4. Swipe up with 3 fingers for Task View, down to show Desktop.",
                "5. Type Bangla or English in the middle box to send directly to your PC.",
                "6. In 'Graphics Tablet', draw on the large canvas to mirror strokes onto Paint/Photoshop/Krita on your PC."
            )
        ),
        GuideSection(
            key = "files",
            titleBn = "ফাইলস, নোট ও Bubble Drop",
            titleEn = "Files, Notes & Bubble Drop",
            stepsBn = listOf(
                "১. ‘ফাইল বেছে নিন’ বাটনে চাপ দিয়ে যেকোনো ছবি, ভিডিও বা ডকুমেন্ট যোগ করুন।",
                "২. Bubble Drop: যোগ করা ফাইলটি আঙুল দিয়ে ডান বা উপরের কিনারায় টেনে নিয়ে যান—পানির ঢেউয়ের মতো সুন্দর নীল অ্যানিমেশন এলে ছেড়ে দিন, ফাইল সাথে সাথে ল্যাপটপে চলে যাবে!",
                "৩. ল্যাপটপে ফাইল এলে রঙিন অ্যানিমেশন দেখাবে এবং চাইলে অটোমেটিক ওপেন হয়ে যাবে।",
                "৪. ল্যাপটপ থেকে ফোনে ফাইল এলে ফোনে নোটিফিকেশন আসবে—ট্যাপ করলেই ওপেন হবে।",
                "৫. ‘ল্যাপটপের ফাইল’ অংশে ক্লিক করে ল্যাপটপের ডাউনলোড/ফোল্ডারের ফাইল ফোনে আনতে পারবেন বা ১০ মিনিটের Guest QR লিংক বানাতে পারবেন।",
                "৬. ‘নোট পাঠান’ বক্সে যেকোনো লেখা বা লিংক লিখে সরাসরি ল্যাপটপে পাঠাতে পারেন।"
            ),
            stepsEn = listOf(
                "1. Tap 'Select Files' to stage photos, videos, or documents.",
                "2. Bubble Drop: drag a staged file toward the right or top edge until the glowing ripple appears, then release to send!",
                "3. Files arriving on the laptop trigger a glowing animation and can auto-open.",
                "4. Files sent from PC show a notification on your phone—tap to open.",
                "5. Expand 'Files on Laptop' to browse/pull PC files or generate a 10-minute Guest QR link.",
                "6. Use the Quick Note box to send text or links straight to your PC."
            )
        ),
        GuideSection(
            key = "remote",
            titleBn = "রিমোট, মিডিয়া ও পাওয়ার কন্ট্রোল",
            titleEn = "Remote, Media & Power Controls",
            stepsBn = listOf(
                "১. গান/ভিডিও Play, Pause, Next, Previous এবং ফোনের ভলিউম বাটন দিয়ে ল্যাপটপের সাউন্ড কমাতে-বাড়াতে পারবেন।",
                "২. পাওয়ার পয়েন্ট বা স্লাইড প্রেজেন্টেশনের জন্য Next/Previous স্লাইড বাটন আছে।",
                "৩. ক্লিপবোর্ড সিঙ্ক দিয়ে ফোন থেকে কপি করা লেখা ল্যাপটপে নিতে পারবেন।",
                "৪. নিজের পছন্দমতো শর্টকাট (যেমন Ctrl+S, Ctrl+Shift+T) যোগ করে রাখতে পারবেন।",
                "৫. Lock, Sleep, Restart ও Shutdown বাটন রয়েছে—প্রতিটি চাপলে কনফার্মেশন চাইবে যাতে ভুল করে বন্ধ না হয়।"
            ),
            stepsEn = listOf(
                "1. Control Play/Pause/Next/Prev and use your phone volume buttons to adjust PC volume.",
                "2. Use slide buttons for PowerPoint / presentation navigation.",
                "3. Sync clipboard text between phone and PC.",
                "4. Save custom keyboard shortcuts (like Ctrl+S).",
                "5. Power buttons (Lock, Sleep, Restart, Shutdown) always ask for confirmation first."
            )
        ),
        GuideSection(
            key = "tools",
            titleBn = "PC সাউন্ড, রিমোট স্ক্রিন ও গেম কন্ট্রোলার",
            titleEn = "PC Audio, Screen & Gamepad",
            stepsBn = listOf(
                "১. ফোনে PC-এর সাউন্ড: সুইচ অন করলে ল্যাপটপের সাউন্ড ফোন স্পিকার বা ব্লুটুথে শুনবেন। ‘Mute PC’ অন রাখলে ল্যাপটপের স্পিকার বন্ধ থাকবে (কিছু পুরনো Realtek ড্রাইভারে মিউট করলে সাউন্ড না এলে Mute PC অফ করে দিন)।",
                "২. ফুলস্ক্রিন রিমোট ডেস্কটপ: ‘ফুলস্ক্রিন রিমোট খুলুন’ চাপলে ফোন আড়াআড়ি (landscape) হয়ে পুরো ল্যাপটপের স্ক্রিন দেখাবে। ট্যাপ = লেফট ক্লিক, চেপে ধরা = রাইট ক্লিক। ডান পাশের হালকা নীল তীর বাটনে চাপ দিলে Exit/Stop অপশন আসবে।",
                "৩. ফুলস্ক্রিন গেম কন্ট্রোলার: এনালগ জয়স্টিক, D-Pad, L1/R1 শোল্ডার, রঙিন ABXY বাটন ও জাইরো স্টিয়ারিং সহ পুরো কনসোলের মতো গেম খেলতে পারবেন।",
                "৪. আলাদা কোনো ড্রাইভার (VDD/OBS/ViGEmBus/VB-Cable) ছাড়াই সব মূল ফিচার কাজ করবে!"
            ),
            stepsEn = listOf(
                "1. PC Sound: stream Windows audio to phone speaker or Bluetooth. Toggle 'Mute PC' to silence laptop speakers (if silent on older Realtek drivers, turn Mute PC off).",
                "2. Fullscreen Remote Desktop: rotates to landscape automatically. Tap = left click, long press = right click. Tap the translucent blue arrow on the right edge to reveal Exit/Stop.",
                "3. Fullscreen Game Controller: horizontal console layout with analog joystick, D-Pad, L1/R1, colored ABXY buttons, and optional Gyro steering.",
                "4. Core features work with zero extra Windows drivers."
            )
        ),
        GuideSection(
            key = "settings",
            titleBn = "সেটিংস ও আপডেট",
            titleEn = "Settings & Updates",
            stepsBn = listOf(
                "১. এখান থেকে অ্যাপের ভাষা (বাংলা / English) ও ৩টি থিম (সাদা / কালো / নীল) বদলাতে পারবেন।",
                "২. নতুন আপডেট এলে অটোমেটিক নোটিফিকেশন আসবে, অথবা ‘আপডেট চেক করুন’ বাটনে চাপ দিয়ে নিজেও চেক করতে পারবেন।",
                "৩. ‘সংরক্ষিত PC’ তালিকা থেকে পুরনো ল্যাপটপ ‘বাতিল’ করতে পারবেন।",
                "৪. ‘ব্যবহার নির্দেশনা’ অংশে যেকোনো সময় সব অপশনের বাংলা গাইড আবার দেখতে বা পপআপগুলো রিসেট করতে পারবেন।"
            ),
            stepsEn = listOf(
                "1. Switch app language (Bangla / English) and choose among 3 themes (White / Black / Blue).",
                "2. Get automatic update notifications or check manually anytime.",
                "3. Manage or remove saved PCs under Trusted PCs.",
                "4. Open any section's guide or reset guide popups under Instructions."
            )
        )
    )

    fun byKey(key: String): GuideSection =
        allSections.firstOrNull { it.key == key } ?: allSections.first()
}

/**
 * Compact header bar placed cleanly at the top of tabs with an Info button
 * that opens that tab's Bangla/English guide dialog anytime.
 */
@Composable
fun TabInfoBar(
    title: String,
    bn: Boolean,
    onInfoClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
                .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                .clickable { onInfoClick() }
                .padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Info,
                contentDescription = "Info",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(15.dp)
            )
            Text(
                text = if (bn) "ইনফো / নিয়ম" else "Info / Guide",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

/**
 * Circular Creator Attribution Card featuring Saied Ahammad's portrait,
 * heartfelt Dua request, and integrity-verified copyright badge.
 */
@Composable
fun CreatorCreditCard(
    bn: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val verified = remember { CreatorAttribution.verifyPhotoIntegrity(context) }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                brush = Brush.horizontalGradient(
                    listOf(Color(0xFF0EA5E9).copy(alpha = 0.55f), Color(0xFF2563EB).copy(alpha = 0.55f))
                ),
                shape = RoundedCornerShape(16.dp)
            ),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Circular portrait with electric navy-blue glow ring
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.sweepGradient(
                                listOf(Color(0xFF0EA5E9), Color(0xFF1D4ED8), Color(0xFF38BDF8), Color(0xFF0EA5E9))
                            )
                        )
                        .padding(3.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.creator_saied_ahammad),
                        contentDescription = CreatorAttribution.nameEn,
                        contentScale = ContentScale.Crop,
                        alignment = Alignment.TopCenter,
                        modifier = Modifier
                            .size(66.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF071A43))
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = if (bn) CreatorAttribution.nameBn else CreatorAttribution.nameEn,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (verified) {
                            Icon(
                                imageVector = Icons.Default.Verified,
                                contentDescription = "Verified",
                                tint = Color(0xFF0EA5E9),
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    if (bn) {
                        Text(
                            text = CreatorAttribution.nameEn,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFF38BDF8)
                        )
                    }
                    Text(
                        text = if (bn) "নির্মাতা ও ডেভেলপার · PC Connector" else "Creator & Developer · PC Connector",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Heartfelt Dua request box
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.09f))
                    .padding(horizontal = 12.dp, vertical = 9.dp)
            ) {
                Text(
                    text = CreatorAttribution.duaText(bn),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    lineHeight = 19.sp
                )
            }

            // Facebook ID & Page buttons + Messenger support message
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        CreatorAttribution.openExternalUrl(context, CreatorAttribution.FACEBOOK_PROFILE_URL)
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(if (bn) "Facebook আইডি" else "Facebook ID", fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = {
                        CreatorAttribution.openExternalUrl(context, CreatorAttribution.FACEBOOK_PAGE_URL)
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(if (bn) "Facebook পেজ" else "Facebook Page", fontSize = 12.sp)
                }
            }
            Text(
                text = CreatorAttribution.messengerHelpText(bn),
                style = MaterialTheme.typography.labelSmall,
                color = Color(0xFF0EA5E9),
                fontWeight = FontWeight.SemiBold
            )

            // Copyright notice
            Text(
                text = CreatorAttribution.copyrightText(bn),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
fun SectionGuideDialog(
    section: GuideSection,
    bn: Boolean,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = if (bn) section.titleBn else section.titleEn,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val steps = if (bn) section.stepsBn else section.stepsEn
                steps.forEach { step ->
                    Text(
                        text = step,
                        style = MaterialTheme.typography.bodySmall,
                        lineHeight = 20.sp
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = if (bn)
                        "যেকোনো সময় উপরের ‘ইনফো / নিয়ম’ বা সেটিংসের ‘ব্যবহার নির্দেশনা’ থেকে এটি আবার দেখতে পারবেন।"
                    else
                        "Reopen this guide anytime from the 'Info / Guide' button or Settings → Instructions.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) {
                Text(if (bn) "বুঝেছি" else "Got it")
            }
        }
    )
}

@Composable
fun WelcomeGuideDialog(
    bn: Boolean,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (bn) "PC Connector-এ স্বাগতম!" else "Welcome to PC Connector!",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = if (bn)
                        "সহজে আপনার অ্যান্ড্রয়েড ফোন ও Windows 10/11 ল্যাপটপ কানেক্ট করার দ্রুত নির্দেশনা:"
                    else
                        "Quick start guide to link your Android phone and Windows 10/11 PC:",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium
                )
                val quickSteps = if (bn) listOf(
                    "১. ফোন ও ল্যাপটপ একই Wi-Fi, হটস্পট বা USB Tethering-এ যুক্ত রাখুন।",
                    "২. ল্যাপটপে PC Connector খুলে ‘কানেক্ট’ ট্যাব থেকে QR কোড স্ক্যান করুন (IP ও MAC অটো-সেভ হবে)।",
                    "৩. ল্যাপটপ স্লিপ/অফ থাকলে Saved PC থেকে ‘ফিঙ্গারপ্রিন্ট চালু / Wake’ ব্যবহার করুন — এর সম্পূর্ণ নিয়ম সেটিংস → ‘ব্যবহার নির্দেশনা’তে দেওয়া আছে।"
                ) else listOf(
                    "1. Keep phone and PC on the same Wi-Fi, hotspot, or USB Tethering.",
                    "2. Open PC Connector on Windows and scan the QR code (saves IP & MAC automatically).",
                    "3. Use 'Fingerprint Wake PC' on your Saved PC card anytime — full hotspot and Wake-on-LAN instructions live under Settings → Instructions."
                )
                quickSteps.forEach { line ->
                    Text(line, style = MaterialTheme.typography.bodySmall, lineHeight = 19.sp)
                }

                Spacer(modifier = Modifier.height(2.dp))
                CreatorCreditCard(bn = bn)
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) {
                Text(if (bn) "শুরু করুন" else "Get Started")
            }
        }
    )
}
