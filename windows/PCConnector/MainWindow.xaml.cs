using System.Diagnostics;
using System.IO;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using System.Windows.Threading;
using Microsoft.Win32;
using PCConnector.Core;
using Localization = PCConnector.Core.Localization;
using PCConnector.Windows;
using QRCoder;

namespace PCConnector;

public partial class MainWindow : Window
{
    private readonly PairedDeviceStore _store;
    private readonly TlsCertificateManager _cert;
    private readonly DiscoveryServer _discovery;
    private readonly GuestShareServer _guestServer;
    private readonly ConnectorServer _server;
    private readonly BubbleDropOverlayWindow _bubbleOverlay;
    private readonly DispatcherTimer _statsTimer;
    private int _activeNav = 0;

    public string CancelButtonLabel => Localization.Get(_store.Settings.Language, "cancel");

    public MainWindow()
    {
        InitializeComponent();
        DataContext = this;

        _store = new PairedDeviceStore();
        if (_store.Settings.Theme is not ("light" or "dark" or "blue"))
        {
            _store.Settings.Theme = "blue";
            _store.Save();
        }

        _cert = new TlsCertificateManager(_store.DataDirectory);
        _discovery = new DiscoveryServer(_store, _cert);
        _guestServer = new GuestShareServer();
        _server = new ConnectorServer(_store, _cert, _guestServer);
        _bubbleOverlay = new BubbleDropOverlayWindow();

        AutoAcceptCheck.IsChecked = _store.Settings.AutoAcceptPairedPhones;
        AutoOpenFilesCheck.IsChecked = _store.Settings.AutoOpenReceivedFiles;
        App.ApplyTheme(_store.Settings.Theme);
        ApplyLocalization();

        _server.OnConnectionApprovalRequested = HandleApprovalAsync;
        _server.OnStatusChanged = name => Dispatcher.Invoke(() => UpdateStatus(name));
        _server.OnNoteReceived = text => Dispatcher.Invoke(() => NotesList.Items.Insert(0, text));
        _server.OnClipboardReceived = text => Dispatcher.Invoke(() =>
        {
            Clipboard.SetText(text);
            NotesList.Items.Insert(0, $"[Clipboard] {text}");
        });
        _server.OnFileTransferUpdated = (_, name, _, detail) =>
            Dispatcher.Invoke(() => TransfersList.Items.Insert(0, $"{name} — {detail}"));
        _server.OnFileReceivedComplete = (fileName, fullPath) => Dispatcher.Invoke(() =>
        {
            _bubbleOverlay.ShowReceivedToast(fileName, _store.Settings.Language);
            if (_store.Settings.AutoOpenReceivedFiles && File.Exists(fullPath))
            {
                try
                {
                    Process.Start(new ProcessStartInfo(fullPath) { UseShellExecute = true });
                }
                catch { }
            }
        });
        _server.OnBubblePreview = info => Dispatcher.Invoke(() => _bubbleOverlay.UpdatePreview(info, _store.Settings.Language));
        _server.OnBubbleCommit = _ => Dispatcher.Invoke(() => _bubbleOverlay.PlayCommitAndHide());
        _server.OnBubbleCancel = _ => Dispatcher.Invoke(() => _bubbleOverlay.PlayCancelAndHide());
        _server.OnPairedDevicesChanged = () => Dispatcher.Invoke(() =>
        {
            RefreshPairedDevices();
            RefreshPairingVisuals();
        });
        _server.OnToolsStateChanged = () => Dispatcher.Invoke(UpdateToolsStatus);

        RefreshPairingVisuals();
        RefreshPairedDevices();
        UpdateStatus("");
        UpdateToolsStatus();

        // Start on Pairing & Settings when no phone is paired yet; otherwise clean Dashboard
        SelectNav(_store.Settings.PairedDevices.Count == 0 ? 3 : 0);

        _statsTimer = new DispatcherTimer { Interval = TimeSpan.FromSeconds(2) };
        _statsTimer.Tick += (_, _) => UpdateStatsDisplay();
        _statsTimer.Start();
        UpdateStatsDisplay();

        _discovery.Start();
        _guestServer.Start();
        _server.Start();
        Closed += MainWindow_Closed;
    }

    private void SelectNav(int index)
    {
        _activeNav = index;
        DashboardView.Visibility = index == 0 ? Visibility.Visible : Visibility.Collapsed;
        FilesView.Visibility = index == 1 ? Visibility.Visible : Visibility.Collapsed;
        ToolsView.Visibility = index == 2 ? Visibility.Visible : Visibility.Collapsed;
        SettingsView.Visibility = index == 3 ? Visibility.Visible : Visibility.Collapsed;

        var accent = (Brush)Application.Current.Resources["AccentBrush"];
        var accentText = (Brush)Application.Current.Resources["AccentTextBrush"];
        var textPrimary = (Brush)Application.Current.Resources["TextPrimaryBrush"];

        var buttons = new[] { NavDashboardBtn, NavFilesBtn, NavToolsBtn, NavSettingsBtn };
        for (int i = 0; i < buttons.Length; i++)
        {
            bool active = i == index;
            buttons[i].Background = active ? accent : Brushes.Transparent;
            buttons[i].Foreground = active ? accentText : textPrimary;
        }
    }

    private void NavDashboardBtn_Click(object sender, RoutedEventArgs e) => SelectNav(0);
    private void NavFilesBtn_Click(object sender, RoutedEventArgs e) => SelectNav(1);
    private void NavToolsBtn_Click(object sender, RoutedEventArgs e) => SelectNav(2);
    private void NavSettingsBtn_Click(object sender, RoutedEventArgs e) => SelectNav(3);

    private void ApplyLocalization()
    {
        string l = _store.Settings.Language;
        bool bn = l == "bn";
        Title = Localization.Get(l, "app_title");

        NavDashboardBtn.Content = Localization.Get(l, "nav_dashboard");
        NavFilesBtn.Content = Localization.Get(l, "nav_files");
        NavToolsBtn.Content = Localization.Get(l, "nav_tools");
        NavSettingsBtn.Content = Localization.Get(l, "nav_settings");

        DashboardHeading.Text = Localization.Get(l, "nav_dashboard");
        ToolsHeading.Text = Localization.Get(l, "nav_tools");
        PairingTitle.Text = Localization.Get(l, "pairing_title");
        PinLabel.Text = Localization.Get(l, "pin_label");
        NewPinBtn.Content = Localization.Get(l, "new_pin");
        CopyQrBtn.Content = Localization.Get(l, "copy_qr");
        PasswordLabel.Text = Localization.Get(l, "password_label");
        SavePasswordBtn.Content = Localization.Get(l, "save_password");
        FingerprintLabel.Text = Localization.Get(l, "fingerprint_label");
        IpsLabel.Text = Localization.Get(l, "ips_label");
        PairedDevicesTitle.Text = Localization.Get(l, "paired_devices");
        NoPairedText.Text = bn ? "এখনো কোনো ফোন পেয়ার করা নেই।" : "No phones paired yet.";
        QuickShowQrBtn.Content = Localization.Get(l, "show_qr_btn");
        AutoAcceptText.Text = Localization.Get(l, "auto_accept");
        AutoOpenFilesText.Text = bn
            ? "ফোন থেকে ছবি/ফাইল এলে ল্যাপটপে অটোমেটিক ওপেন হবে"
            : "Auto-open received photos/files on laptop";

        DropZoneText.Text = Localization.Get(l, "drop_zone");
        SendFileBtn.Content = Localization.Get(l, "send_file");
        OpenFolderBtn.Content = Localization.Get(l, "open_folder");
        SendClipboardBtn.Content = Localization.Get(l, "send_clipboard");
        GuestShareBtn.Content = Localization.Get(l, "guest_share");
        FilesTitle.Text = Localization.Get(l, "files_title");
        NotesTitle.Text = Localization.Get(l, "notes_title");
        DisconnectBtn.Content = Localization.Get(l, "disconnect");
        GuideBtn.Content = bn ? "ব্যবহার নির্দেশনা" : "User Guide";
        UpdateBtn.Content = bn ? "আপডেট চেক" : "Check Update";
        CreatorNameText.Text = bn
            ? $"{CreatorAttribution.NameBn} ({CreatorAttribution.NameEn})"
            : CreatorAttribution.NameEn;
        CreatorDuaText.Text = bn ? CreatorAttribution.DuaBn : CreatorAttribution.DuaEn;
        CreatorCopyrightText.Text = bn ? CreatorAttribution.CopyrightBn : CreatorAttribution.CopyrightEn;
        FbProfileBtn.Content = bn ? "Facebook আইডি" : "Facebook ID";
        FbPageBtn.Content = bn ? "Facebook পেজ" : "Facebook Page";
        CreatorHelpText.Text = bn ? "যদি কোনো সমস্যা হয়, মেসেঞ্জারে জানান!" : "If you face any issue, message me on Messenger!";
        ThemeBtn.Content = _store.Settings.Theme switch
        {
            "light" => bn ? "সাদা" : "Light",
            "dark" => bn ? "কালো" : "Black",
            _ => bn ? "নীল" : "Blue"
        };

        RefreshPairedDevices();
        UpdateStatus(_server.ConnectedDeviceName);
        SelectNav(_activeNav);
    }

    private void UpdateStatsDisplay()
    {
        var s = SystemStatsProvider.ReadSnapshot();
        StatCpuText.Text = $"{s.CpuPercent:0.0}%";
        StatRamText.Text = $"{s.RamUsedGb:0.0} / {s.RamTotalGb:0.0} GB";
        StatDiskText.Text = $"{s.DiskFreeGb:0.0} GB free";
    }

    private void UpdateToolsStatus()
    {
        bool bn = _store.Settings.Language == "bn";
        string err = _server.AudioLastError;
        AudioStreamStatusText.Text = _server.IsAudioStreaming
            ? (bn ? "PC অডিও স্ট্রিম (WASAPI): চালু আছে ●" : "PC Audio Stream (WASAPI): Active ●")
            : !string.IsNullOrWhiteSpace(err)
                ? (bn ? $"PC অডিও ত্রুটি: {err}" : $"PC Audio Error: {err}")
                : (bn ? "PC অডিও স্ট্রিম (WASAPI): বন্ধ" : "PC Audio Stream (WASAPI): Standby");
        ScreenStreamStatusText.Text = _server.IsScreenStreaming
            ? (bn ? "লাইভ রিমোট স্ক্রিন: চালু আছে ●" : "Live Remote Screen: Active ●")
            : (bn ? "লাইভ রিমোট স্ক্রিন: বন্ধ" : "Live Remote Screen: Standby");
    }

    private void RefreshPairingVisuals()
    {
        PinText.Text = _server.CurrentPin;
        FingerprintText.Text = _cert.FingerprintSha256;
        var ips = DiscoveryServer.GetLocalIPv4Addresses();
        string ipStr = ips.Count > 0 ? string.Join("  ·  ", ips) : "No active LAN IP found";
        IpsText.Text = ipStr;
        HeroIpsText.Text = ipStr;

        string qrJson = _server.BuildQrPayloadJson();
        using var gen = new QRCodeGenerator();
        using var data = gen.CreateQrCode(qrJson, QRCodeGenerator.ECCLevel.Q);
        var pngBytes = new PngByteQRCode(data).GetGraphic(6);
        using var ms = new MemoryStream(pngBytes);
        var bmp = new BitmapImage();
        bmp.BeginInit();
        bmp.CacheOption = BitmapCacheOption.OnLoad;
        bmp.StreamSource = ms;
        bmp.EndInit();
        QrImage.Source = bmp;
    }

    private void RefreshPairedDevices()
    {
        var list = _store.Settings.PairedDevices.ToList();
        PairedDevicesList.ItemsSource = null;
        PairedDevicesList.ItemsSource = list;
        NoPairedText.Visibility = list.Count == 0 ? Visibility.Visible : Visibility.Collapsed;
    }

    private void UpdateStatus(string deviceName)
    {
        string l = _store.Settings.Language;
        bool bn = l == "bn";
        if (string.IsNullOrWhiteSpace(deviceName))
        {
            StatusText.Text = Localization.Get(l, "status_listening");
            HeroConnectionTitle.Text = bn ? "ফোনের সংযোগের অপেক্ষায়…" : "Waiting for phone connection…";
            DisconnectBtn.Visibility = Visibility.Collapsed;
        }
        else
        {
            StatusText.Text = $"{Localization.Get(l, "status_connected")} {deviceName}";
            HeroConnectionTitle.Text = bn ? $"সংযুক্ত: {deviceName}" : $"Connected: {deviceName}";
            DisconnectBtn.Visibility = Visibility.Visible;
            // Tuck pairing/QR away cleanly into Settings when connected!
            if (_activeNav == 3)
            {
                SelectNav(0);
            }
        }
    }

    private Task<bool> HandleApprovalAsync(string deviceName, string remoteIp, string deviceId)
    {
        var tcs = new TaskCompletionSource<bool>();
        Dispatcher.Invoke(() =>
        {
            string l = _store.Settings.Language;
            var result = MessageBox.Show(
                this,
                $"{Localization.Get(l, "accept_prompt")}\n\n{deviceName}\nIP: {remoteIp}",
                Localization.Get(l, "accept_title"),
                MessageBoxButton.YesNo,
                MessageBoxImage.Question,
                MessageBoxResult.No);
            tcs.SetResult(result == MessageBoxResult.Yes);
        });
        return tcs.Task;
    }

    private void AutoAcceptCheck_Changed(object sender, RoutedEventArgs e)
    {
        if (_store == null) return;
        _store.Settings.AutoAcceptPairedPhones = AutoAcceptCheck.IsChecked == true;
        _store.Save();
    }

    private void AutoOpenFilesCheck_Changed(object sender, RoutedEventArgs e)
    {
        if (_store == null) return;
        _store.Settings.AutoOpenReceivedFiles = AutoOpenFilesCheck.IsChecked == true;
        _store.Save();
    }

    private void NewPinBtn_Click(object sender, RoutedEventArgs e)
    {
        _server.RegeneratePin();
        RefreshPairingVisuals();
    }

    private void CopyQrBtn_Click(object sender, RoutedEventArgs e)
    {
        Clipboard.SetText(_server.BuildQrPayloadJson());
    }

    private void SavePasswordBtn_Click(object sender, RoutedEventArgs e)
    {
        _store.SetPassword(PasswordInput.Password);
        PasswordInput.Clear();
        MessageBox.Show(this, _store.HasPassword ? "Password enabled." : "Password cleared.", "PC Connector");
    }

    private void LangBtn_Click(object sender, RoutedEventArgs e)
    {
        _store.Settings.Language = _store.Settings.Language == "bn" ? "en" : "bn";
        _store.Save();
        ApplyLocalization();
    }

    private void ThemeBtn_Click(object sender, RoutedEventArgs e)
    {
        _store.Settings.Theme = _store.Settings.Theme switch
        {
            "blue" => "dark",
            "dark" => "light",
            _ => "blue"
        };
        _store.Save();
        App.ApplyTheme(_store.Settings.Theme);
        ApplyLocalization();
    }

    private void GuideBtn_Click(object sender, RoutedEventArgs e)
    {
        bool bn = _store.Settings.Language == "bn";
        string msg = bn
            ? "PC Connector ব্যবহার নির্দেশনা:\n\n" +
              "১. কানেক্ট করা: ফোন ও ল্যাপটপ একই Wi-Fi বা মোবাইল হটস্পটে যুক্ত করুন। ‘পেয়ারিং ও সেটিংস’ ট্যাবে থাকা QR কোড ফোন থেকে স্ক্যান করুন অথবা ৬ সংখ্যার PIN দিন।\n\n" +
              "২. ফাইল ও Bubble Drop: ‘ফাইল ও নোট’ ট্যাবে যেকোনো ফাইল ড্র্যাগ-অ্যান্ড-ড্রপ করলেই ফোনে চলে যাবে। ফোন থেকে ফাইল পাঠালে রঙিন অ্যানিমেশন দেখাবে ও চাইলে অটো-ওপেন হবে।\n\n" +
              "৩. অডিও ও রিমোট টুলস: ফোন থেকেই PC-এর সাউন্ড, রিমোট ডেস্কটপ, গেম কন্ট্রোলার ও গ্রাফিক্স ট্যাবলেট চালাতে পারবেন (মূল ফিচারগুলোর জন্য কোনো আলাদা ড্রাইভার লাগে না)।\n\n" +
              "৪. নিরাপদ অটো-রিসিভ: একবার ফোন পেয়ার হয়ে গেলে পরের বার অটোমেটিক কানেক্ট হয়ে যাবে।\n\n" +
              $"{CreatorAttribution.DuaBn}\n{CreatorAttribution.CopyrightBn}"
            : "PC Connector User Guide:\n\n" +
              "1. Connect: Keep phone and PC on the same Wi-Fi or hotspot. Scan the QR code inside 'Pairing & Settings' or enter the 6-digit PIN.\n\n" +
              "2. Files & Bubble Drop: Drag & drop files into 'Files & Notes' to send to your phone. Incoming files show a glowing toast and can auto-open.\n\n" +
              "3. Audio & Tools: Stream PC sound, Remote Desktop, Gamepad, and Graphics Tablet directly from your phone (zero extra drivers required for core features).\n\n" +
              "4. Auto-Reconnect: Paired phones reconnect automatically.\n\n" +
              $"{CreatorAttribution.DuaEn}\n{CreatorAttribution.CopyrightEn}";
        MessageBox.Show(this, msg, bn ? "ব্যবহার নির্দেশনা — PC Connector" : "PC Connector Guide", MessageBoxButton.OK, MessageBoxImage.Information);
    }

    private async void UpdateBtn_Click(object sender, RoutedEventArgs e)
    {
        UpdateBtn.IsEnabled = false;
        try
        {
            var info = await UpdateChecker.CheckAsync();
            bool bn = _store.Settings.Language == "bn";
            if (!string.IsNullOrWhiteSpace(info.ErrorMessage))
            {
                MessageBox.Show(this, bn ? $"আপডেট চেক করা যায়নি: {info.ErrorMessage}" : $"Update check failed: {info.ErrorMessage}", "PC Connector");
            }
            else if (info.HasUpdate)
            {
                var answer = MessageBox.Show(
                    this,
                    bn
                        ? $"নতুন ভার্সন পাওয়া গেছে: v{info.LatestVersion}\n(বর্তমান: v{info.CurrentVersion})\n\nএখনই ডাউনলোড করবেন?"
                        : $"New version available: v{info.LatestVersion}\n(Current: v{info.CurrentVersion})\n\nDownload now?",
                    "PC Connector Update",
                    MessageBoxButton.YesNo,
                    MessageBoxImage.Information);
                if (answer == MessageBoxResult.Yes)
                {
                    Process.Start(new ProcessStartInfo(info.DownloadUrl) { UseShellExecute = true });
                }
            }
            else
            {
                MessageBox.Show(
                    this,
                    bn
                        ? $"আপনি সর্বশেষ ভার্সন ব্যবহার করছেন (v{info.CurrentVersion})।"
                        : $"You are on the latest version (v{info.CurrentVersion}).",
                    "PC Connector");
            }
        }
        finally
        {
            UpdateBtn.IsEnabled = true;
        }
    }

    private void DisconnectBtn_Click(object sender, RoutedEventArgs e)
    {
        _server.DisconnectActiveClient();
    }

    private void RemoveDeviceBtn_Click(object sender, RoutedEventArgs e)
    {
        if (sender is Button { Tag: string id })
        {
            _store.RemoveDevice(id);
            RefreshPairedDevices();
        }
    }

    private void SendFileBtn_Click(object sender, RoutedEventArgs e)
    {
        var dlg = new OpenFileDialog { Multiselect = true };
        if (dlg.ShowDialog(this) == true)
        {
            foreach (var file in dlg.FileNames)
            {
                _ = _server.SendFileToPhoneAsync(file);
            }
        }
    }

    private void OpenFolderBtn_Click(object sender, RoutedEventArgs e)
    {
        Directory.CreateDirectory(_store.Settings.ReceiveFolder);
        Process.Start(new ProcessStartInfo("explorer.exe", _store.Settings.ReceiveFolder) { UseShellExecute = true });
    }

    private void SendClipboardBtn_Click(object sender, RoutedEventArgs e)
    {
        if (Clipboard.ContainsText())
        {
            string text = Clipboard.GetText();
            _ = _server.SendClipboardToPhoneAsync(text);
        }
    }

    private void GuestShareBtn_Click(object sender, RoutedEventArgs e)
    {
        var dlg = new OpenFileDialog();
        if (dlg.ShowDialog(this) != true) return;
        var entry = _guestServer.CreateShare(dlg.FileName, 10);
        if (entry == null) return;

        GuestLinkText.Text = $"Guest (10 min): {entry.Url}  ({entry.FileName})";
        Clipboard.SetText(entry.Url);

        using var gen = new QRCodeGenerator();
        using var data = gen.CreateQrCode(entry.Url, QRCodeGenerator.ECCLevel.Q);
        var pngBytes = new PngByteQRCode(data).GetGraphic(5);
        using var ms = new MemoryStream(pngBytes);
        var bmp = new BitmapImage();
        bmp.BeginInit();
        bmp.CacheOption = BitmapCacheOption.OnLoad;
        bmp.StreamSource = ms;
        bmp.EndInit();
        GuestQrImage.Source = bmp;
        GuestQrImage.Visibility = Visibility.Visible;
    }

    private static void OpenUrl(string url)
    {
        try
        {
            Process.Start(new ProcessStartInfo(url) { UseShellExecute = true });
        }
        catch
        {
            try
            {
                Process.Start(new ProcessStartInfo("cmd.exe", $"/c start \"\" \"{url}\"")
                {
                    CreateNoWindow = true,
                    UseShellExecute = false
                });
            }
            catch
            {
                Clipboard.SetText(url);
                MessageBox.Show($"Could not open browser automatically.\nThe link has been copied:\n{url}", "PC Connector");
            }
        }
    }

    private void OpenVddBtn_Click(object sender, RoutedEventArgs e) =>
        OpenUrl("https://github.com/VirtualDrivers/Virtual-Display-Driver/releases/latest");

    private void OpenObsBtn_Click(object sender, RoutedEventArgs e) =>
        OpenUrl("https://obsproject.com/download");

    private void OpenVigemBtn_Click(object sender, RoutedEventArgs e) =>
        OpenUrl("https://github.com/nefarius/ViGEmBus/releases/latest");

    private void OpenVbCableBtn_Click(object sender, RoutedEventArgs e) =>
        OpenUrl("https://vb-audio.com/Cable/");

    private void FbProfileBtn_Click(object sender, RoutedEventArgs e) =>
        OpenUrl(CreatorAttribution.FacebookProfileUrl);

    private void FbPageBtn_Click(object sender, RoutedEventArgs e) =>
        OpenUrl(CreatorAttribution.FacebookPageUrl);

    private void Window_DragOver(object sender, DragEventArgs e)
    {
        e.Effects = e.Data.GetDataPresent(DataFormats.FileDrop) ? DragDropEffects.Copy : DragDropEffects.None;
        e.Handled = true;
    }

    private void Window_Drop(object sender, DragEventArgs e)
    {
        if (e.Data.GetDataPresent(DataFormats.FileDrop) &&
            e.Data.GetData(DataFormats.FileDrop) is string[] files)
        {
            SelectNav(1);
            foreach (var path in files.Where(File.Exists))
            {
                _ = _server.SendFileToPhoneAsync(path);
            }
        }
    }

    private void MainWindow_Closed(object? sender, EventArgs e)
    {
        _statsTimer.Stop();
        _bubbleOverlay.Close();
        _discovery.Dispose();
        _guestServer.Dispose();
        _server.Dispose();
    }
}
