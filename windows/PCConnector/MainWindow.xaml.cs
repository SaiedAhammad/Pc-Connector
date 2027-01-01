using System.Diagnostics;
using System.IO;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media.Imaging;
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

    public MainWindow()
    {
        InitializeComponent();

        _store = new PairedDeviceStore();
        _cert = new TlsCertificateManager(_store.DataDirectory);
        _discovery = new DiscoveryServer(_store, _cert);
        _guestServer = new GuestShareServer();
        _server = new ConnectorServer(_store, _cert, _guestServer);
        _bubbleOverlay = new BubbleDropOverlayWindow();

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
        _server.OnBubblePreview = info => Dispatcher.Invoke(() => _bubbleOverlay.UpdatePreview(info, _store.Settings.Language));
        _server.OnBubbleCommit = _ => Dispatcher.Invoke(() => _bubbleOverlay.PlayCommitAndHide());
        _server.OnBubbleCancel = _ => Dispatcher.Invoke(() => _bubbleOverlay.PlayCancelAndHide());
        _server.OnPairedDevicesChanged = () => Dispatcher.Invoke(() =>
        {
            RefreshPairedDevices();
            RefreshPairingVisuals();
        });

        RefreshPairingVisuals();
        RefreshPairedDevices();
        UpdateStatus("");

        _discovery.Start();
        _guestServer.Start();
        _server.Start();
        Closed += MainWindow_Closed;
    }

    private void ApplyLocalization()
    {
        string l = _store.Settings.Language;
        Title = Localization.Get(l, "app_title");
        PairingTitle.Text = Localization.Get(l, "pairing_title");
        PinLabel.Text = Localization.Get(l, "pin_label");
        NewPinBtn.Content = Localization.Get(l, "new_pin");
        CopyQrBtn.Content = Localization.Get(l, "copy_qr");
        PasswordLabel.Text = Localization.Get(l, "password_label");
        SavePasswordBtn.Content = Localization.Get(l, "save_password");
        FingerprintLabel.Text = Localization.Get(l, "fingerprint_label");
        IpsLabel.Text = Localization.Get(l, "ips_label");
        PairedDevicesTitle.Text = Localization.Get(l, "paired_devices");
        DropZoneText.Text = Localization.Get(l, "drop_zone");
        SendFileBtn.Content = Localization.Get(l, "send_file");
        OpenFolderBtn.Content = Localization.Get(l, "open_folder");
        SendClipboardBtn.Content = Localization.Get(l, "send_clipboard");
        GuestShareBtn.Content = Localization.Get(l, "guest_share");
        FilesTitle.Text = Localization.Get(l, "files_title");
        NotesTitle.Text = Localization.Get(l, "notes_title");
        DisconnectBtn.Content = Localization.Get(l, "disconnect");
        UpdateBtn.Content = l == "bn" ? "আপডেট চেক" : "Check Update";
        UpdateStatus(_server.ConnectedDeviceName);
    }

    private void RefreshPairingVisuals()
    {
        PinText.Text = _server.CurrentPin;
        FingerprintText.Text = _cert.FingerprintSha256;
        var ips = DiscoveryServer.GetLocalIPv4Addresses();
        IpsText.Text = ips.Count > 0 ? string.Join("  ·  ", ips) : "No active LAN IP found";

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
        PairedDevicesList.ItemsSource = null;
        PairedDevicesList.ItemsSource = _store.Settings.PairedDevices.ToList();
    }

    private void UpdateStatus(string deviceName)
    {
        string l = _store.Settings.Language;
        if (string.IsNullOrWhiteSpace(deviceName))
        {
            StatusText.Text = Localization.Get(l, "status_listening");
            DisconnectBtn.Visibility = Visibility.Collapsed;
        }
        else
        {
            StatusText.Text = $"{Localization.Get(l, "status_connected")} {deviceName}";
            DisconnectBtn.Visibility = Visibility.Visible;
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
        _store.Settings.Theme = _store.Settings.Theme == "dark" ? "light" : "dark";
        _store.Save();
        App.ApplyTheme(_store.Settings.Theme);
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
        var pngBytes = new PngByteQRCode(data).GetGraphic(6);
        using var ms = new MemoryStream(pngBytes);
        var bmp = new BitmapImage();
        bmp.BeginInit();
        bmp.CacheOption = BitmapCacheOption.OnLoad;
        bmp.StreamSource = ms;
        bmp.EndInit();
        QrImage.Source = bmp;
    }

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
            foreach (var path in files.Where(File.Exists))
            {
                _ = _server.SendFileToPhoneAsync(path);
            }
        }
    }

    private void MainWindow_Closed(object? sender, EventArgs e)
    {
        _bubbleOverlay.Close();
        _discovery.Dispose();
        _guestServer.Dispose();
        _server.Dispose();
    }
}
