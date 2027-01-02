using System.Diagnostics;
using System.IO;
using System.Net.Http;
using System.Text.RegularExpressions;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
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
    private static readonly HttpClient CameraHttp = new() { Timeout = Timeout.InfiniteTimeSpan };
    private readonly BubbleDropOverlayWindow _bubbleOverlay;
    private readonly ScreenRecorderService _recorder;
    private readonly RecorderOverlayWindow _recorderOverlay;
    private readonly VirtualCameraPublisher _virtualCam = new();
    private readonly DispatcherTimer _statsTimer;
    private CancellationTokenSource? _camCts;
    private int _camRotationDeg;
    private bool _camMirrored;
    private bool _syncingRecorderUi;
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
        _recorder = new ScreenRecorderService();
        _recorderOverlay = new RecorderOverlayWindow(_recorder, () => _store.Settings.Language, PromptAndStartRecording);
        _recorder.OnStateChanged = () => Dispatcher.BeginInvoke(RefreshRecorderUi);
        _recorder.OnCameraFrame = bmp => _recorderOverlay.UpdateCameraFrame(bmp);
        _recorder.OnRawCameraJpeg = jpeg =>
        {
            bool sendVcam = false;
            try { sendVcam = Dispatcher.Invoke(() => SendToVirtualCamCheck.IsChecked == true); } catch { }
            if (sendVcam)
            {
                _virtualCam.SendJpegFrame(jpeg, _camRotationDeg, _camMirrored);
            }
        };
        _recorder.OnRecordingSaved = path => Dispatcher.BeginInvoke(() =>
        {
            bool bn = _store.Settings.Language == "bn";
            RecorderLastSavedText.Text = bn
                ? $"সেভ হয়েছে: {path}"
                : $"Saved: {path}";
        });
        _recorder.OnAutoStopped = path => Dispatcher.BeginInvoke(() =>
        {
            bool bn = _store.Settings.Language == "bn";
            RecorderLastSavedText.Text = bn
                ? $"সিলেক্ট করা অ্যাপটি বন্ধ হওয়ায় রেকর্ডিং অটো-সেভ হয়েছে: {path}"
                : $"Selected app was closed — recording auto-saved: {path}";
        });

        AutoAcceptCheck.IsChecked = _store.Settings.AutoAcceptPairedPhones;
        AutoOpenFilesCheck.IsChecked = _store.Settings.AutoOpenReceivedFiles;
        App.ApplyTheme(_store.Settings.Theme);
        ApplyLocalization();

        _server.OnConnectionApprovalRequested = HandleApprovalAsync;
        _server.OnStatusChanged = name => Dispatcher.Invoke(() => UpdateStatus(name));
        _server.OnNoteReceived = text => Dispatcher.Invoke(() =>
        {
            NotesList.Items.Insert(0, text);
            TryExtractCameraUrl(text);
        });
        _server.OnClipboardReceived = text => Dispatcher.Invoke(() =>
        {
            Clipboard.SetText(text);
            NotesList.Items.Insert(0, $"[Clipboard] {text}");
        });
        _server.OnFileTransferUpdated = (_, name, _, detail) =>
            Dispatcher.BeginInvoke(() =>
            {
                if (!detail.StartsWith("Sending to phone…", StringComparison.OrdinalIgnoreCase) ||
                    detail.EndsWith("0%", StringComparison.Ordinal) ||
                    detail.Equals("Sending to phone…", StringComparison.OrdinalIgnoreCase))
                {
                    TransfersList.Items.Insert(0, $"{name} — {detail}");
                }
                else if (TransfersList.Items.Count > 0 && TransfersList.Items[0] is string top && top.StartsWith(name + " —", StringComparison.Ordinal))
                {
                    TransfersList.Items[0] = $"{name} — {detail}";
                }

                if (detail.StartsWith("Sending to phone", StringComparison.OrdinalIgnoreCase))
                {
                    var pctText = detail.Split(' ').LastOrDefault()?.TrimEnd('%') ?? "";
                    if (int.TryParse(pctText, out int pct))
                    {
                        _bubbleOverlay.UpdateSendingProgress(name, pct, _store.Settings.Language);
                    }
                    else
                    {
                        _bubbleOverlay.ShowSendingToast(name, done: false, _store.Settings.Language);
                    }
                }
                else if (detail.StartsWith("Sent to phone", StringComparison.OrdinalIgnoreCase))
                {
                    _bubbleOverlay.ShowSendingToast(name, done: true, _store.Settings.Language);
                }
                else if (detail.StartsWith("Error:", StringComparison.OrdinalIgnoreCase))
                {
                    _bubbleOverlay.ShowSendingErrorToast(name, detail.Substring(6).Trim(), _store.Settings.Language);
                }
            });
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
        _server.OnRecorderCommand = (action, value) => Dispatcher.BeginInvoke(() => HandleRemoteRecorderCommand(action, value));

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

        UnlockUserInput.Text = Environment.UserName;
        UnlockToggleCheck.IsChecked = _store.Settings.AllowRemoteUnlock;
        UnlockCredentialManager.Instance.SetRuntimeEnabled(_store.Settings.AllowRemoteUnlock);
        RefreshUnlockUi();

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

        FilesNotesHeading.Text = bn ? "ফাইল ও নোট" : "Files & Notes";
        DropZoneText.Text = Localization.Get(l, "drop_zone");
        SendFileBtn.Content = Localization.Get(l, "send_file");
        OpenFolderBtn.Content = Localization.Get(l, "open_folder");
        OpenFolderMiniBtn.Content = bn ? "ফোল্ডার খুলুন" : "Open Folder";
        SendClipboardBtn.Content = Localization.Get(l, "send_clipboard");
        GuestShareBtn.Content = Localization.Get(l, "guest_share");
        FilesTitle.Text = Localization.Get(l, "files_title");
        NotesTitle.Text = Localization.Get(l, "notes_title");
        CopyNoteBtn.Content = bn ? "কপি" : "Copy";
        OpenNotepadBtn.Content = bn ? "নোটপ্যাডে খুলুন" : "Open in Notepad";
        SaveNoteBtn.Content = bn ? "সেভ (.txt)" : "Save .txt";
        ClearNotesBtn.Content = bn ? "সব মুছুন" : "Clear";
        SendNoteBtn.Content = bn ? "পাঠান" : "Send Note";

        CamPreviewTitle.Text = bn ? "ফোন ক্যামেরা লাইভ প্রিভিউ" : "Live Phone Camera Preview";
        CamStartBtn.Content = bn ? "প্রিভিউ চালু" : "Start Preview";
        CamStopBtn.Content = bn ? "বন্ধ" : "Stop";
        UpdateCamTransformLabels();
        CamOpenBrowserBtn.Content = bn ? "ব্রাউজারে খুলুন" : "Open in Browser";
        CamPlaceholderText.Text = bn
            ? "ফোন অ্যাপে ক্যামেরা চালু করে উপরের ‘প্রিভিউ চালু’ বাটনে চাপ দিন — এখান থেকেই অ্যাঙ্গেল ও আলো ঠিক করতে পারবেন।"
            : "Start Phone Camera on your Android app, then click Start Preview to check angle, lighting & framing right here.";
        if (_camCts == null)
        {
            CamPreviewStatusText.Text = bn ? "বন্ধ" : "Stopped";
        }
        LiveStreamsTitle.Text = bn ? "লাইভ ফোন স্ট্রিম" : "Live Phone Streams";
        SendInputReadyText.Text = bn
            ? "গেমপ্যাড ও গ্রাফিক্স ট্যাবলেট: কোনো অতিরিক্ত ড্রাইভার ছাড়াই প্রস্তুত।"
            : "Gamepad & Graphics Tablet: Built-in zero-driver Windows SendInput ready.";
        DriversTitle.Text = bn ? "ঐচ্ছিক ফ্রি Windows 10/11 ভার্চুয়াল ড্রাইভার" : "Optional Free Windows 10/11 Virtual Drivers";
        SendToVirtualCamCheck.Content = bn
            ? "লাইভ ক্যামেরা সরাসরি “PC Connector Camera”-তে পাঠান (Zoom / Google Meet / Messenger — কোনো OBS লাগবে না)"
            : "Feed live phone video to \"PC Connector Camera\" (Zoom / Google Meet / Messenger / Discord — no OBS needed)";
        RegisterCamBtn.Content = bn ? "ক্যামেরা রেজিস্টার করুন" : "Register PC Connector Camera";
        BuiltInCamDriverTitle.Text = bn ? "PC Connector Camera (অ্যাপের ভেতরেই বিল্ট-ইন — OBS লাগবে না!)" : "PC Connector Camera (Built-in — No OBS Needed!)";
        BuiltInCamDriverDesc.Text = bn
            ? "ইনস্টলার নিজেই Zoom, Google Meet, Messenger ও Discord-এ “PC Connector Camera” যোগ করে দেয়। না দেখালে পাশের বাটনে চাপ দিন।"
            : "Auto-registered by Setup for Zoom, Google Meet, Messenger & Discord. Click to re-register if needed.";
        BuiltInCamRegBtn.Content = bn ? "ক্যামেরা রেজিস্টার" : "Register Camera";
        FloatingRecorderSidebarBtn.Content = bn ? "স্ক্রিন রেকর্ডার" : "Screen Recorder";
        RecorderTitle.Text = bn ? "বিল্ট-ইন স্ক্রিন রেকর্ডার (ড্রাইভার ছাড়াই)" : "Built-in Screen Recorder (No Drivers Needed)";
        RecorderDesc.Text = bn
            ? "শুরু করার সময় বেছে নিতে পারবেন: পুরো স্ক্রিন, নির্দিষ্ট জায়গা সিলেক্ট, অথবা শুধু একটি অ্যাপ (অন্য অ্যাপে গেলেও শুধু ওই অ্যাপই রেকর্ড হবে)। ল্যাপটপ স্পিকার মিউট রাখলেও সাউন্ড রেকর্ড হবে! ফ্লোটিং প্যানেল রেকর্ডে উঠবে না।"
            : "Choose Full Screen, Select Area (drag region), or Single App Window (stays isolated even behind other apps). Keeps recording audio when laptop speakers are muted! Floating panel stays hidden from capture.";
        RecSysAudioCheck.Content = bn ? "PC / অ্যাপ সাউন্ড রেকর্ড (মিউট থাকলেও চলবে)" : "Record PC / App Audio (Mute-Safe)";
        RecMicCheck.Content = bn ? "মাইক্রোফোন (আমার কথা)" : "Record Microphone (My Voice)";
        RecPhoneCamCheck.Content = bn ? "ফোনের ক্যামেরা ওভারলে" : "Include Phone Camera Overlay";
        ShowRecorderPanelBtn.Content = bn ? "ফ্লোটিং কর্নার প্যানেল খুলুন" : "Open Floating Corner Panel";
        OpenRecordingsFolderBtn.Content = bn ? "রেকর্ডিং ফোল্ডার" : "Open Recordings Folder";
        RefreshRecorderUi();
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

        RefreshUnlockUi();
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
            if (string.IsNullOrWhiteSpace(CameraUrlInput.Text) && !string.IsNullOrWhiteSpace(_server.ConnectedDeviceIp))
            {
                CameraUrlInput.Text = $"http://{_server.ConnectedDeviceIp}:4747/video";
            }
            if (!string.IsNullOrWhiteSpace(CameraUrlInput.Text))
            {
                _recorder.CameraUrl = CameraUrlInput.Text.Trim();
            }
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

    private void RefreshUnlockUi()
    {
        bool bn = _store.Settings.Language == "bn";
        bool installed = UnlockCredentialManager.Instance.IsCredProvRegistered && UnlockCredentialManager.Instance.HasSavedCredentials;
        bool active = UnlockCredentialManager.Instance.IsEnabled;

        UnlockTitleText.Text = bn
            ? "Win+L ফিঙ্গারপ্রিন্ট আনলক (বিল্ট-ইন)"
            : "Win+L Fingerprint Unlock (Built-in)";
        UnlockDescText.Text = bn
            ? "PC Connector-এর নিজস্ব বিল্ট-ইন Credential Provider দিয়ে ফোনের ফিঙ্গারপ্রিন্টে Win+L / Sleep আনলক করুন। একবার সেটআপ করলে উপরে এক ক্লিকেই যেকোনো সময় ON বা OFF করতে পারবেন — পাসওয়ার্ড বারবার দিতে হবে না।"
            : "Unlock your locked Windows screen (Win+L / Sleep) with your phone's fingerprint using PC Connector's own built-in Credential Provider. Once set up, switch it ON or OFF anytime in 1 click without re-entering your password.";
        UnlockToggleText.Text = bn
            ? "ফোনের ফিঙ্গারপ্রিন্ট দিয়ে Windows আনলক চালু রাখুন (তাৎক্ষণিক ON / OFF)"
            : "Allow phone fingerprint to unlock Windows (instant ON / OFF)";
        UnlockToggleCheck.IsEnabled = installed;
        UnlockUserLabel.Text = bn ? "Windows ইউজারনেম" : "Windows Username";
        UnlockPassLabel.Text = bn ? "Windows পাসওয়ার্ড (DPAPI এনক্রিপ্টেড)" : "Windows Password (DPAPI Encrypted)";
        EnableUnlockBtn.Content = installed
            ? (bn ? "পাসওয়ার্ড আপডেট" : "Update Password")
            : (bn ? "Win+L আনলক চালু করুন" : "Enable Win+L Unlock");
        DisableUnlockBtn.Content = bn ? "স্থায়ীভাবে মুছুন" : "Remove Completely";
        DisableUnlockBtn.IsEnabled = UnlockCredentialManager.Instance.IsCredProvRegistered || UnlockCredentialManager.Instance.HasSavedCredentials;

        if (active)
        {
            UnlockStatusBadge.Text = bn ? "চালু আছে ●" : "Enabled ●";
            UnlockStatusBadge.Foreground = (Brush)Application.Current.Resources["SuccessBrush"];
        }
        else if (installed)
        {
            UnlockStatusBadge.Text = bn ? "সাময়িকভাবে বন্ধ (OFF)" : "Paused (OFF)";
            UnlockStatusBadge.Foreground = new SolidColorBrush(Color.FromRgb(0xF5, 0x9E, 0x0B));
        }
        else
        {
            UnlockStatusBadge.Text = bn ? "সেটআপ করা নেই" : "Not Set Up";
            UnlockStatusBadge.Foreground = (Brush)Application.Current.Resources["TextMutedBrush"];
        }
    }

    private void UnlockToggleCheck_Changed(object sender, RoutedEventArgs e)
    {
        if (_store == null) return;
        bool on = UnlockToggleCheck.IsChecked == true;
        _store.Settings.AllowRemoteUnlock = on;
        _store.Save();
        UnlockCredentialManager.Instance.SetRuntimeEnabled(on);
        RefreshUnlockUi();
    }

    private void EnableUnlockBtn_Click(object sender, RoutedEventArgs e)
    {
        bool bn = _store.Settings.Language == "bn";
        string user = UnlockUserInput.Text.Trim();
        string pass = UnlockPassInput.Password;

        if (string.IsNullOrWhiteSpace(user) || string.IsNullOrEmpty(pass))
        {
            UnlockNoteText.Foreground = (Brush)Application.Current.Resources["DangerBrush"];
            UnlockNoteText.Text = bn
                ? "অনুগ্রহ করে Windows ইউজারনেম ও পাসওয়ার্ড দিন (PIN নয়, আসল অ্যাকাউন্ট পাসওয়ার্ড)।"
                : "Please enter your Windows username and password (account password, not PIN).";
            return;
        }

        var (ok, message) = UnlockCredentialManager.Instance.InstallAndEnable(user, pass);
        UnlockPassInput.Clear();
        if (ok)
        {
            _store.Settings.AllowRemoteUnlock = true;
            _store.Save();
            UnlockToggleCheck.IsChecked = true;
        }

        UnlockNoteText.Foreground = ok
            ? (Brush)Application.Current.Resources["SuccessBrush"]
            : (Brush)Application.Current.Resources["DangerBrush"];
        UnlockNoteText.Text = message;
        RefreshUnlockUi();
    }

    private void DisableUnlockBtn_Click(object sender, RoutedEventArgs e)
    {
        var (ok, message) = UnlockCredentialManager.Instance.DisableAndUninstall();
        UnlockPassInput.Clear();
        _store.Settings.AllowRemoteUnlock = true;
        _store.Save();
        UnlockNoteText.Foreground = ok
            ? (Brush)Application.Current.Resources["SuccessBrush"]
            : (Brush)Application.Current.Resources["DangerBrush"];
        UnlockNoteText.Text = message;
        RefreshUnlockUi();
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
                        ? $"নতুন ভার্সন পাওয়া গেছে: v{info.LatestVersion}\n(বর্তমান: v{info.CurrentVersion})\n\nঅ্যাপের ভেতর থেকেই অটো ডাউনলোড ও আপডেট করবেন? (পুরোনো অ্যাপ আনইনস্টল করতে হবে না।)"
                        : $"New version available: v{info.LatestVersion}\n(Current: v{info.CurrentVersion})\n\nDownload and update in-place now? (No need to uninstall first.)",
                    "PC Connector Update",
                    MessageBoxButton.YesNo,
                    MessageBoxImage.Information);
                if (answer == MessageBoxResult.Yes)
                {
                    var progress = new Progress<int>(pct =>
                    {
                        Dispatcher.BeginInvoke(() =>
                        {
                            UpdateBtn.Content = bn ? $"আপডেট হচ্ছে {pct}%" : $"Updating {pct}%";
                        });
                    });
                    string? err = await UpdateChecker.DownloadAndLaunchUpdateAsync(info, progress);
                    if (err == null)
                    {
                        Close();
                        return;
                    }
                    UpdateBtn.Content = bn ? "আপডেট চেক" : "Check Update";
                    MessageBox.Show(this, bn ? $"আপডেট নামাতে সমস্যা হয়েছে: {err}" : $"Update download failed: {err}", "PC Connector");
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
            UpdateBtn.Content = _store.Settings.Language == "bn" ? "আপডেট চেক" : "Check Update";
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

    private string? GetSelectedOrAllNotesText()
    {
        if (NotesList.SelectedItem is string selected && !string.IsNullOrWhiteSpace(selected))
        {
            return selected;
        }
        if (NotesList.Items.Count == 0) return null;
        return string.Join(Environment.NewLine + Environment.NewLine + "---" + Environment.NewLine + Environment.NewLine,
            NotesList.Items.Cast<object>().Select(x => x.ToString() ?? ""));
    }

    private void CopyNoteBtn_Click(object sender, RoutedEventArgs e)
    {
        var text = GetSelectedOrAllNotesText();
        if (!string.IsNullOrWhiteSpace(text))
        {
            Clipboard.SetText(text);
        }
    }

    private void OpenTextInNotepad(string text)
    {
        try
        {
            string tempFile = Path.Combine(Path.GetTempPath(), $"PCConnector_Note_{DateTime.Now:yyyyMMdd_HHmmss}.txt");
            File.WriteAllText(tempFile, text);
            Process.Start(new ProcessStartInfo("notepad.exe", $"\"{tempFile}\"") { UseShellExecute = true });
        }
        catch (Exception ex)
        {
            MessageBox.Show(this, ex.Message, "PC Connector");
        }
    }

    private void OpenNotepadBtn_Click(object sender, RoutedEventArgs e)
    {
        var text = GetSelectedOrAllNotesText();
        if (string.IsNullOrWhiteSpace(text))
        {
            bool bn = _store.Settings.Language == "bn";
            MessageBox.Show(this, bn ? "খোলার মতো কোনো নোট নেই।" : "No notes to open yet.", "PC Connector");
            return;
        }
        OpenTextInNotepad(text);
    }

    private void NotesList_MouseDoubleClick(object sender, MouseButtonEventArgs e)
    {
        if (NotesList.SelectedItem is string selected && !string.IsNullOrWhiteSpace(selected))
        {
            OpenTextInNotepad(selected);
        }
    }

    private void SaveNoteBtn_Click(object sender, RoutedEventArgs e)
    {
        var text = GetSelectedOrAllNotesText();
        if (string.IsNullOrWhiteSpace(text)) return;
        var dlg = new SaveFileDialog
        {
            Filter = "Text Files (*.txt)|*.txt|All Files (*.*)|*.*",
            FileName = $"PCConnector_Notes_{DateTime.Now:yyyyMMdd}.txt"
        };
        if (dlg.ShowDialog(this) == true)
        {
            File.WriteAllText(dlg.FileName, text);
        }
    }

    private void ClearNotesBtn_Click(object sender, RoutedEventArgs e)
    {
        NotesList.Items.Clear();
    }

    private async void SendNoteBtn_Click(object sender, RoutedEventArgs e)
    {
        string text = NoteInput.Text.Trim();
        if (string.IsNullOrEmpty(text)) return;
        NoteInput.Clear();
        NotesList.Items.Insert(0, $"[PC] {text}");
        await _server.SendNoteToPhoneAsync(text);
    }

    private void NoteInput_KeyDown(object sender, KeyEventArgs e)
    {
        if (e.Key == Key.Enter)
        {
            e.Handled = true;
            SendNoteBtn_Click(sender, e);
        }
    }

    private void TransfersList_MouseDoubleClick(object sender, MouseButtonEventArgs e)
    {
        if (TransfersList.SelectedItem is not string entry) return;
        string namePart = entry.Split(" — ")[0].Trim();
        string candidate = Path.Combine(_store.Settings.ReceiveFolder, namePart);
        try
        {
            if (File.Exists(candidate))
            {
                Process.Start(new ProcessStartInfo(candidate) { UseShellExecute = true });
            }
            else
            {
                Directory.CreateDirectory(_store.Settings.ReceiveFolder);
                Process.Start(new ProcessStartInfo("explorer.exe", _store.Settings.ReceiveFolder) { UseShellExecute = true });
            }
        }
        catch { }
    }

    private void TryExtractCameraUrl(string noteText)
    {
        var match = Regex.Match(noteText, @"http://[^\s]+:4747/video", RegexOptions.IgnoreCase);
        if (match.Success)
        {
            CameraUrlInput.Text = match.Value;
            _recorder.CameraUrl = match.Value;
        }
    }

    private void UpdateCamTransformLabels()
    {
        bool bn = _store.Settings.Language == "bn";
        CameraRotateTransform.Angle = _camRotationDeg;
        CameraFlipTransform.ScaleX = _camMirrored ? -1 : 1;
        _recorder.CameraRotationDeg = _camRotationDeg;
        _recorder.MirrorPhoneCamera = _camMirrored;
        CamRotateBtn.Content = bn ? $"↻ ৯০° ঘোরান ({_camRotationDeg}°)" : $"↻ Rotate 90° ({_camRotationDeg}°)";
        CamFlipBtn.Content = _camMirrored
            ? (bn ? "⇄ মিরর: চালু" : "⇄ Mirror: ON")
            : (bn ? "⇄ মিরর / ফ্লিপ" : "⇄ Mirror / Flip");
    }

    private void RefreshRecorderUi()
    {
        if (_recorder == null || _syncingRecorderUi) return;
        _syncingRecorderUi = true;
        try
        {
            bool bn = _store.Settings.Language == "bn";
            RecSysAudioCheck.IsChecked = _recorder.RecordSystemAudio;
            RecMicCheck.IsChecked = _recorder.RecordMic;
            RecPhoneCamCheck.IsChecked = _recorder.IncludePhoneCamera;

            if (_recorder.IsRecording)
            {
                var el = _recorder.Elapsed;
                string ts = el.TotalHours >= 1
                    ? $"{(int)el.TotalHours:00}:{el.Minutes:00}:{el.Seconds:00}"
                    : $"{el.Minutes:00}:{el.Seconds:00}";

                string targetName = _recorder.CurrentTarget.DisplayName;
                string targetSuffix = string.IsNullOrWhiteSpace(targetName) ? "" : $" · {targetName}";

                RecPauseResumeBtn.Visibility = Visibility.Visible;
                RecStartStopBtn.Content = bn ? "■ শেষ ও সেভ করুন" : "■ End & Save";
                RecStartStopBtn.Background = new SolidColorBrush(Color.FromRgb(0x99, 0x1B, 0x1B));

                if (_recorder.IsPaused)
                {
                    RecorderStatusText.Text = bn ? $"বিরতিতে আছে — {ts}{targetSuffix}" : $"Paused — {ts}{targetSuffix}";
                    RecorderStatusText.Foreground = new SolidColorBrush(Color.FromRgb(0xF5, 0x9E, 0x0B));
                    RecPauseResumeBtn.Content = bn ? "▶ আবার চালু করুন" : "▶ Resume";
                    RecPauseResumeBtn.Background = new SolidColorBrush(Color.FromRgb(0x05, 0x96, 0x69));
                }
                else
                {
                    RecorderStatusText.Text = bn ? $"রেকর্ডিং চলছে ● {ts}{targetSuffix}" : $"Recording ● {ts}{targetSuffix}";
                    RecorderStatusText.Foreground = (Brush)Application.Current.Resources["DangerBrush"];
                    RecPauseResumeBtn.Content = bn ? "❚❚ বিরতি (Pause)" : "❚❚ Pause";
                    RecPauseResumeBtn.Background = new SolidColorBrush(Color.FromRgb(0xD9, 0x77, 0x06));
                }
            }
            else
            {
                RecorderStatusText.Text = string.IsNullOrWhiteSpace(_recorder.LastError)
                    ? (bn ? "প্রস্তুত" : "Ready")
                    : _recorder.LastError;
                RecorderStatusText.Foreground = string.IsNullOrWhiteSpace(_recorder.LastError)
                    ? (Brush)Application.Current.Resources["SuccessBrush"]
                    : (Brush)Application.Current.Resources["DangerBrush"];
                RecPauseResumeBtn.Visibility = Visibility.Collapsed;
                RecStartStopBtn.Content = bn ? "● রেকর্ড শুরু করুন" : "● Start Recording";
                RecStartStopBtn.Background = new SolidColorBrush(Color.FromRgb(0xDC, 0x26, 0x26));
            }
            _recorderOverlay.RefreshUi();
        }
        finally
        {
            _syncingRecorderUi = false;
        }
    }

    private void SyncRecorderCameraUrl()
    {
        string url = CameraUrlInput.Text.Trim();
        if (string.IsNullOrWhiteSpace(url) && !string.IsNullOrWhiteSpace(_server.ConnectedDeviceIp))
        {
            url = $"http://{_server.ConnectedDeviceIp}:4747/video";
            CameraUrlInput.Text = url;
        }
        _recorder.CameraUrl = url;
    }

    private void RecOption_Changed(object sender, RoutedEventArgs e)
    {
        if (_recorder == null || _syncingRecorderUi) return;
        SyncRecorderCameraUrl();
        _recorder.RecordSystemAudio = RecSysAudioCheck.IsChecked == true;
        _recorder.RecordMic = RecMicCheck.IsChecked == true;
        _recorder.IncludePhoneCamera = RecPhoneCamCheck.IsChecked == true;
        _recorderOverlay.RefreshUi();
    }

    private void PromptAndStartRecording()
    {
        SyncRecorderCameraUrl();
        bool bn = _store.Settings.Language == "bn";
        bool wasOverlayVisible = _recorderOverlay.IsVisible;

        var picker = new CaptureSourceDialog(bn);
        if (IsVisible && WindowState != WindowState.Minimized)
        {
            picker.Owner = this;
        }

        if (picker.ShowDialog() != true)
        {
            return;
        }

        RecordingTarget? chosenTarget = picker.SelectedTarget;

        if (picker.RequestRegionSelection)
        {
            if (wasOverlayVisible) _recorderOverlay.Hide();
            var regionWin = new RegionSelectorWindow(bn);
            bool? regionOk = regionWin.ShowDialog();
            if (wasOverlayVisible) _recorderOverlay.Show();

            if (regionOk != true)
            {
                return;
            }

            var r = regionWin.SelectedPixelRegion;
            chosenTarget = new RecordingTarget
            {
                Mode = RecordingMode.Region,
                Region = r,
                DisplayName = bn ? $"এরিয়া ({r.Width}×{r.Height})" : $"Region ({r.Width}×{r.Height})"
            };
        }

        if (chosenTarget == null) return;

        bool started = _recorder.Start(chosenTarget);
        if (started)
        {
            if (!_recorderOverlay.IsVisible)
            {
                _recorderOverlay.Show();
            }
            if (chosenTarget.Mode == RecordingMode.SingleWindow &&
                !string.IsNullOrWhiteSpace(_recorder.ActiveAudioMode))
            {
                RecorderLastSavedText.Text = bn
                    ? $"রেকর্ডিং উৎস: {chosenTarget.DisplayName} ({_recorder.ActiveAudioMode})"
                    : $"Recording: {chosenTarget.DisplayName} ({_recorder.ActiveAudioMode})";
            }
        }
        else if (!string.IsNullOrWhiteSpace(_recorder.LastError))
        {
            MessageBox.Show(this, _recorder.LastError, "PC Connector", MessageBoxButton.OK, MessageBoxImage.Warning);
        }
        RefreshRecorderUi();
    }

    private void RecPauseResumeBtn_Click(object sender, RoutedEventArgs e)
    {
        _recorder.TogglePause();
        RefreshRecorderUi();
    }

    private void RecStartStopBtn_Click(object sender, RoutedEventArgs e)
    {
        if (_recorder.IsRecording)
        {
            _recorder.Stop();
            RefreshRecorderUi();
        }
        else
        {
            PromptAndStartRecording();
        }
    }

    private void ShowRecorderPanelBtn_Click(object sender, RoutedEventArgs e)
    {
        SyncRecorderCameraUrl();
        _recorderOverlay.RefreshUi();
        if (!_recorderOverlay.IsVisible)
        {
            _recorderOverlay.Show();
        }
        _recorderOverlay.Activate();
    }

    private void OpenRecordingsFolderBtn_Click(object sender, RoutedEventArgs e)
    {
        try
        {
            Directory.CreateDirectory(_recorder.OutputDirectory);
            Process.Start(new ProcessStartInfo("explorer.exe", _recorder.OutputDirectory) { UseShellExecute = true });
        }
        catch { }
    }

    private void HandleRemoteRecorderCommand(string action, bool? value)
    {
        SyncRecorderCameraUrl();
        switch (action.ToLowerInvariant())
        {
            case "show_panel":
                if (!_recorderOverlay.IsVisible) _recorderOverlay.Show();
                _recorderOverlay.Activate();
                break;
            case "start":
                _recorder.Start();
                if (!_recorderOverlay.IsVisible) _recorderOverlay.Show();
                break;
            case "pause":
                _recorder.Pause();
                break;
            case "resume":
                _recorder.Resume();
                break;
            case "toggle_pause":
                _recorder.TogglePause();
                break;
            case "stop":
            case "end":
                _recorder.Stop();
                break;
            case "toggle_record":
                if (_recorder.IsRecording) _recorder.Stop();
                else
                {
                    _recorder.Start();
                    if (!_recorderOverlay.IsVisible) _recorderOverlay.Show();
                }
                break;
            case "toggle_mic":
                _recorder.RecordMic = value ?? !_recorder.RecordMic;
                break;
            case "toggle_cam":
                _recorder.IncludePhoneCamera = value ?? !_recorder.IncludePhoneCamera;
                if (_recorder.IncludePhoneCamera && !_recorderOverlay.IsVisible) _recorderOverlay.Show();
                break;
            case "toggle_sys_audio":
                _recorder.RecordSystemAudio = value ?? !_recorder.RecordSystemAudio;
                break;
        }
        RefreshRecorderUi();
    }

    private void CamRotateBtn_Click(object sender, RoutedEventArgs e)
    {
        _camRotationDeg = (_camRotationDeg + 90) % 360;
        UpdateCamTransformLabels();
    }

    private void CamFlipBtn_Click(object sender, RoutedEventArgs e)
    {
        _camMirrored = !_camMirrored;
        UpdateCamTransformLabels();
    }

    private void RegisterCamBtn_Click(object sender, RoutedEventArgs e)
    {
        bool bn = _store.Settings.Language == "bn";
        bool ok = VirtualCameraPublisher.RegisterVirtualCamera(out string err);
        if (ok)
        {
            MessageBox.Show(this,
                bn
                    ? "“PC Connector Camera” সফলভাবে চালু হয়েছে! এখন Zoom, Google Meet বা Messenger রিস্টার্ট করে ক্যামেরা লিস্ট থেকে “PC Connector Camera” বেছে নিন (কোনো OBS লাগবে না)।"
                    : "\"PC Connector Camera\" registered successfully! Restart Zoom, Google Meet, or Messenger and select \"PC Connector Camera\" (no OBS needed).",
                "PC Connector Camera", MessageBoxButton.OK, MessageBoxImage.Information);
        }
        else
        {
            MessageBox.Show(this,
                bn
                    ? $"ক্যামেরা রেজিস্টার করা যায়নি:\n{err}"
                    : $"Could not register PC Connector Camera:\n{err}",
                "PC Connector Camera", MessageBoxButton.OK, MessageBoxImage.Warning);
        }
    }

    private void CamOpenBrowserBtn_Click(object sender, RoutedEventArgs e)
    {
        string raw = CameraUrlInput.Text.Trim();
        if (string.IsNullOrWhiteSpace(raw) && !string.IsNullOrWhiteSpace(_server.ConnectedDeviceIp))
        {
            raw = $"http://{_server.ConnectedDeviceIp}:4747/";
            CameraUrlInput.Text = $"http://{_server.ConnectedDeviceIp}:4747/video";
        }
        if (string.IsNullOrWhiteSpace(raw)) return;
        string pageUrl = raw.EndsWith("/video", StringComparison.OrdinalIgnoreCase)
            ? raw[..^6] + "/"
            : raw;
        OpenUrl(pageUrl);
    }

    private void CamStartBtn_Click(object sender, RoutedEventArgs e)
    {
        bool bn = _store.Settings.Language == "bn";
        string url = CameraUrlInput.Text.Trim();
        if (string.IsNullOrWhiteSpace(url) && !string.IsNullOrWhiteSpace(_server.ConnectedDeviceIp))
        {
            url = $"http://{_server.ConnectedDeviceIp}:4747/video";
            CameraUrlInput.Text = url;
        }
        if (string.IsNullOrWhiteSpace(url))
        {
            MessageBox.Show(this,
                bn
                    ? "প্রথমে ফোনের ক্যামেরা স্ট্রিম চালু করুন অথবা এখানে http://PHONE_IP:4747/video লিখুন।"
                    : "Start Phone Camera on Android first, or enter http://PHONE_IP:4747/video here.",
                "PC Connector");
            return;
        }
        if (!url.StartsWith("http://", StringComparison.OrdinalIgnoreCase) &&
            !url.StartsWith("https://", StringComparison.OrdinalIgnoreCase))
        {
            url = "http://" + url;
            CameraUrlInput.Text = url;
        }

        StopCameraPreview();
        _camCts = new CancellationTokenSource();
        var ct = _camCts.Token;
        CamStartBtn.IsEnabled = false;
        CamStopBtn.IsEnabled = true;
        CamPreviewStatusText.Text = bn ? "সংযুক্ত হচ্ছে…" : "Connecting…";
        CamPreviewStatusText.Foreground = (Brush)Application.Current.Resources["AccentBrush"];
        _ = RunMjpegPreviewAsync(url, ct);
    }

    private void CamStopBtn_Click(object sender, RoutedEventArgs e) => StopCameraPreview();

    private void StopCameraPreview()
    {
        var old = _camCts;
        _camCts = null;
        if (old != null)
        {
            try { old.Cancel(); } catch { }
            old.Dispose();
        }
        bool bn = _store.Settings.Language == "bn";
        CamStartBtn.IsEnabled = true;
        CamStopBtn.IsEnabled = false;
        CamPreviewStatusText.Text = bn ? "বন্ধ" : "Stopped";
        CamPreviewStatusText.Foreground = (Brush)Application.Current.Resources["TextMutedBrush"];
        CameraPreviewImage.Source = null;
        CamPlaceholderText.Visibility = Visibility.Visible;
    }

    private async Task RunMjpegPreviewAsync(string url, CancellationToken ct)
    {
        bool bn = _store.Settings.Language == "bn";
        try
        {
            using var resp = await CameraHttp.GetAsync(url, HttpCompletionOption.ResponseHeadersRead, ct);
            resp.EnsureSuccessStatusCode();
            using var stream = await resp.Content.ReadAsStreamAsync(ct);

            var readBuf = new byte[16384];
            using var frameBuf = new MemoryStream(128 * 1024);
            bool inFrame = false;
            byte prev = 0;
            bool firstFrameShown = false;

            while (!ct.IsCancellationRequested)
            {
                int n = await stream.ReadAsync(readBuf, ct);
                if (n <= 0) break;

                for (int i = 0; i < n; i++)
                {
                    byte b = readBuf[i];
                    if (!inFrame)
                    {
                        if (prev == 0xFF && b == 0xD8)
                        {
                            inFrame = true;
                            frameBuf.SetLength(0);
                            frameBuf.WriteByte(0xFF);
                            frameBuf.WriteByte(0xD8);
                        }
                    }
                    else
                    {
                        if (frameBuf.Length < 8 * 1024 * 1024)
                        {
                            frameBuf.WriteByte(b);
                        }
                        else
                        {
                            // Guard against malformed stream runaway
                            inFrame = false;
                            frameBuf.SetLength(0);
                            prev = b;
                            continue;
                        }

                        if (prev == 0xFF && b == 0xD9)
                        {
                            byte[] jpegBytes = frameBuf.ToArray();
                            inFrame = false;
                            frameBuf.SetLength(0);

                            // Feed directly into "PC Connector Camera" DirectShow filter (Zoom / Meet / Messenger)
                            bool sendVcam = false;
                            try { sendVcam = Dispatcher.Invoke(() => SendToVirtualCamCheck.IsChecked == true); } catch { }
                            if (sendVcam)
                            {
                                _virtualCam.SendJpegFrame(jpegBytes, _camRotationDeg, _camMirrored);
                            }

                            try
                            {
                                using var ms = new MemoryStream(jpegBytes, writable: false);
                                var bmp = new BitmapImage();
                                bmp.BeginInit();
                                bmp.CacheOption = BitmapCacheOption.OnLoad;
                                bmp.StreamSource = ms;
                                bmp.EndInit();
                                bmp.Freeze();

                                _ = Dispatcher.BeginInvoke(() =>
                                {
                                    if (ct.IsCancellationRequested) return;
                                    CameraPreviewImage.Source = bmp;
                                    if (!firstFrameShown)
                                    {
                                        firstFrameShown = true;
                                        CamPlaceholderText.Visibility = Visibility.Collapsed;
                                        CamPreviewStatusText.Text = bn ? "লাইভ ●" : "Live ●";
                                        CamPreviewStatusText.Foreground = (Brush)Application.Current.Resources["SuccessBrush"];
                                    }
                                });
                            }
                            catch { }
                        }
                    }
                    prev = b;
                }
            }
        }
        catch (OperationCanceledException)
        {
            return;
        }
        catch (Exception ex)
        {
            _ = Dispatcher.BeginInvoke(() =>
            {
                if (ct.IsCancellationRequested) return;
                StopCameraPreview();
                CamPreviewStatusText.Text = bn ? $"সংযুক্ত হয়নি: {ex.Message}" : $"Disconnected: {ex.Message}";
                CamPreviewStatusText.Foreground = (Brush)Application.Current.Resources["DangerBrush"];
            });
            return;
        }

        _ = Dispatcher.BeginInvoke(() =>
        {
            if (!ct.IsCancellationRequested)
            {
                StopCameraPreview();
            }
        });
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

    private void DropZone_DragEnter(object sender, DragEventArgs e)
    {
        if (e.Data.GetDataPresent(DataFormats.FileDrop))
        {
            DropZoneBorder.BorderBrush = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#10B981"));
            DropZoneBorder.BorderThickness = new Thickness(2.5);
            e.Effects = DragDropEffects.Copy;
        }
        else
        {
            e.Effects = DragDropEffects.None;
        }
    }

    private void DropZone_DragLeave(object sender, DragEventArgs e)
    {
        DropZoneBorder.SetResourceReference(Border.BorderBrushProperty, "AccentBrush");
        DropZoneBorder.BorderThickness = new Thickness(1.5);
    }

    private void Window_DragOver(object sender, DragEventArgs e)
    {
        e.Effects = e.Data.GetDataPresent(DataFormats.FileDrop) ? DragDropEffects.Copy : DragDropEffects.None;
        e.Handled = true;
    }

    private void Window_Drop(object sender, DragEventArgs e)
    {
        DropZoneBorder.SetResourceReference(Border.BorderBrushProperty, "AccentBrush");
        DropZoneBorder.BorderThickness = new Thickness(1.5);
        if (e.Data.GetDataPresent(DataFormats.FileDrop) &&
            e.Data.GetData(DataFormats.FileDrop) is string[] files)
        {
            SelectNav(1);
            foreach (var path in files.Where(File.Exists))
            {
                _ = _server.SendFileToPhoneAsync(path);
            }
            e.Handled = true;
        }
    }

    private void MainWindow_Closed(object? sender, EventArgs e)
    {
        StopCameraPreview();
        _virtualCam.Dispose();
        _recorder.Dispose();
        _recorderOverlay.Close();
        _statsTimer.Stop();
        _bubbleOverlay.Close();
        _discovery.Dispose();
        _guestServer.Dispose();
        _server.Dispose();
        UnlockCredentialManager.Instance.Dispose();
    }
}
