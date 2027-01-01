namespace PCConnector.Core;

public static class Localization
{
    public static string Get(string lang, string key)
    {
        bool bn = lang == "bn";
        return key switch
        {
            "app_title" => "PC Connector",
            "status_listening" => bn ? "ফোনের সংযোগের অপেক্ষায় (TLS চালু)" : "Waiting for phone (TLS active)",
            "status_connected" => bn ? "সংযুক্ত ও অনুমোদিত:" : "Connected & accepted:",
            "pairing_title" => bn ? "নিরাপত্তা ও পেয়ারিং" : "Security & Pairing",
            "pin_label" => bn ? "৬-অঙ্কের পেয়ারিং কোড" : "6-digit Pairing Code",
            "new_pin" => bn ? "নতুন কোড" : "New Code",
            "password_label" => bn ? "ঐচ্ছিক পাসওয়ার্ড (খালি রাখলে শুধু কোড লাগবে)" : "Optional password (leave blank for code only)",
            "save_password" => bn ? "পাসওয়ার্ড সংরক্ষণ" : "Save Password",
            "fingerprint_label" => bn ? "TLS সার্টিফিকেট ফিঙ্গারপ্রিন্ট (SHA-256)" : "TLS Certificate Fingerprint (SHA-256)",
            "ips_label" => bn ? "নেটওয়ার্ক IP (Wi-Fi / Hotspot / USB Tethering)" : "Network IPs (Wi-Fi / Hotspot / USB Tethering)",
            "drop_zone" => bn ? "ফোনে পাঠাতে এখানে যেকোনো ফাইল ড্র্যাগ-অ্যান্ড-ড্রপ করুন" : "Drag & drop any file here to send to phone",
            "notes_title" => bn ? "ফোন থেকে আসা নোট" : "Notes from Phone",
            "files_title" => bn ? "ফাইল ট্রান্সফার" : "File Transfers",
            "open_folder" => bn ? "ফোল্ডার খুলুন" : "Open Folder",
            "send_file" => bn ? "ফাইল পাঠান" : "Send File",
            "paired_devices" => bn ? "পেয়ার করা ফোন" : "Paired Phones",
            "disconnect" => bn ? "বিচ্ছিন্ন করুন" : "Disconnect",
            "remove" => bn ? "মুছুন" : "Remove",
            "accept_title" => bn ? "সংযোগের অনুরোধ" : "Connection Request",
            "accept_prompt" => bn ? "এই ফোনটি আপনার ল্যাপটপে সংযুক্ত হতে চায়:" : "This phone wants to connect to your laptop:",
            "accept_btn" => bn ? "Accept (অনুমোদন)" : "Accept",
            "reject_btn" => bn ? "Reject (বাতিল)" : "Reject",
            "copy_qr" => bn ? "QR JSON কপি করুন" : "Copy QR JSON",
            "send_clipboard" => bn ? "ক্লিপবোর্ড ফোনে পাঠান" : "Send Clipboard to Phone",
            "guest_share" => bn ? "গেস্ট QR লিংক (১০ মিনিট)" : "Guest QR Link (10 min)",
            "guest_revoke" => bn ? "লিংক বন্ধ করুন" : "Revoke Link",
            "bubble_incoming" => bn ? "Bubble Drop আসছে…" : "Incoming Bubble Drop…",
            "bubble_release" => bn ? "ফোনে ছেড়ে দিলেই সেভ হবে" : "Release on phone to drop",
            _ => key
        };
    }
}
