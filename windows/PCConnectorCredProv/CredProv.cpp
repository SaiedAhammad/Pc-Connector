#include "CredProv.h"
#include "guid.h"
#include "helpers.h"
#include <vector>
#include <cstring>

static const CREDENTIAL_PROVIDER_FIELD_DESCRIPTOR s_rgFieldDescriptors[SFI_NUM_FIELDS] = {
    { SFI_TILEIMAGE,     CPFT_TILE_IMAGE,    const_cast<LPWSTR>(L"Image"),               CPFG_CREDENTIAL_PROVIDER_LOGO },
    { SFI_LARGE_TEXT,    CPFT_LARGE_TEXT,    const_cast<LPWSTR>(L"Title"),               CPFG_CREDENTIAL_PROVIDER_LABEL },
    { SFI_SMALL_TEXT,    CPFT_SMALL_TEXT,    const_cast<LPWSTR>(L"Status"),              GUID_NULL },
    { SFI_SUBMIT_BUTTON, CPFT_SUBMIT_BUTTON, const_cast<LPWSTR>(L"Unlock"),              GUID_NULL },
};

static bool ReadExactPipe(HANDLE hPipe, void* buffer, DWORD bytesToRead, HANDLE hStopEvent)
{
    BYTE* p = static_cast<BYTE*>(buffer);
    DWORD total = 0;
    while (total < bytesToRead)
    {
        if (WaitForSingleObject(hStopEvent, 0) == WAIT_OBJECT_0) return false;
        DWORD avail = 0;
        if (!PeekNamedPipe(hPipe, nullptr, 0, nullptr, &avail, nullptr))
            return false;
        if (avail == 0)
        {
            if (WaitForSingleObject(hStopEvent, 40) == WAIT_OBJECT_0) return false;
            continue;
        }
        DWORD toRead = bytesToRead - total;
        if (toRead > avail) toRead = avail;
        DWORD read = 0;
        if (!ReadFile(hPipe, p + total, toRead, &read, nullptr) || read == 0)
            return false;
        total += read;
    }
    return true;
}

static void SecureClearString(std::wstring& s)
{
    if (!s.empty())
    {
        SecureZeroMemory(&s[0], s.size() * sizeof(wchar_t));
        s.clear();
    }
}

// =========================================================================
// CPCConnectorCredential
// =========================================================================

CPCConnectorCredential::CPCConnectorCredential()
    : _cRef(1),
      _cpus(CPUS_INVALID),
      _pCredEvents(nullptr),
      _hasPendingUnlock(false)
{
    InitializeCriticalSection(&_lock);
    DllAddRef();
}

CPCConnectorCredential::~CPCConnectorCredential()
{
    EnterCriticalSection(&_lock);
    ClearPendingUnlockLocked();
    LeaveCriticalSection(&_lock);
    if (_pCredEvents) { _pCredEvents->Release(); _pCredEvents = nullptr; }
    DeleteCriticalSection(&_lock);
    DllRelease();
}

void CPCConnectorCredential::ClearPendingUnlockLocked()
{
    SecureClearString(_domain);
    SecureClearString(_user);
    SecureClearString(_pass);
    _hasPendingUnlock = false;
}

HRESULT CPCConnectorCredential::Initialize(CREDENTIAL_PROVIDER_USAGE_SCENARIO cpus)
{
    _cpus = cpus;
    return S_OK;
}

void CPCConnectorCredential::SetPendingUnlock(const std::wstring& domain, const std::wstring& user, const std::wstring& pass)
{
    EnterCriticalSection(&_lock);
    _domain = domain;
    _user = user;
    _pass = pass;
    _hasPendingUnlock = !_user.empty() && !_pass.empty();
    LeaveCriticalSection(&_lock);
}

bool CPCConnectorCredential::HasPendingUnlock()
{
    EnterCriticalSection(&_lock);
    bool v = _hasPendingUnlock;
    LeaveCriticalSection(&_lock);
    return v;
}

IFACEMETHODIMP_(ULONG) CPCConnectorCredential::AddRef()
{
    return InterlockedIncrement(&_cRef);
}

IFACEMETHODIMP_(ULONG) CPCConnectorCredential::Release()
{
    LONG cRef = InterlockedDecrement(&_cRef);
    if (!cRef) delete this;
    return cRef;
}

IFACEMETHODIMP CPCConnectorCredential::QueryInterface(REFIID riid, void** ppv)
{
    if (!ppv) return E_INVALIDARG;
    *ppv = nullptr;
    if (riid == __uuidof(IUnknown) || riid == __uuidof(ICredentialProviderCredential))
    {
        *ppv = static_cast<ICredentialProviderCredential*>(this);
        AddRef();
        return S_OK;
    }
    return E_NOINTERFACE;
}

IFACEMETHODIMP CPCConnectorCredential::Advise(ICredentialProviderCredentialEvents* pcpce)
{
    if (_pCredEvents) { _pCredEvents->Release(); _pCredEvents = nullptr; }
    _pCredEvents = pcpce;
    if (_pCredEvents) _pCredEvents->AddRef();
    return S_OK;
}

IFACEMETHODIMP CPCConnectorCredential::UnAdvise()
{
    if (_pCredEvents) { _pCredEvents->Release(); _pCredEvents = nullptr; }
    return S_OK;
}

IFACEMETHODIMP CPCConnectorCredential::SetSelected(BOOL* pbAutoLogon)
{
    if (pbAutoLogon) *pbAutoLogon = HasPendingUnlock() ? TRUE : FALSE;
    return S_OK;
}

IFACEMETHODIMP CPCConnectorCredential::SetDeselected()
{
    return S_OK;
}

IFACEMETHODIMP CPCConnectorCredential::GetFieldState(
    DWORD dwFieldID,
    CREDENTIAL_PROVIDER_FIELD_STATE* pcpfs,
    CREDENTIAL_PROVIDER_FIELD_INTERACTIVE_STATE* pcpfis)
{
    if (!pcpfs || !pcpfis) return E_INVALIDARG;
    *pcpfis = CPFIS_NONE;
    switch (dwFieldID)
    {
    case SFI_TILEIMAGE:
    case SFI_LARGE_TEXT:
        *pcpfs = CPFS_DISPLAY_IN_BOTH;
        return S_OK;
    case SFI_SMALL_TEXT:
        *pcpfs = CPFS_DISPLAY_IN_SELECTED_TILE;
        return S_OK;
    case SFI_SUBMIT_BUTTON:
        *pcpfs = CPFS_DISPLAY_IN_SELECTED_TILE;
        return S_OK;
    default:
        return E_INVALIDARG;
    }
}

IFACEMETHODIMP CPCConnectorCredential::GetStringValue(DWORD dwFieldID, LPWSTR* ppwsz)
{
    if (!ppwsz) return E_INVALIDARG;
    *ppwsz = nullptr;
    switch (dwFieldID)
    {
    case SFI_LARGE_TEXT:
        return SHStrDupW(L"PC Connector Fingerprint", ppwsz);
    case SFI_SMALL_TEXT:
        return SHStrDupW(
            HasPendingUnlock()
                ? L"Fingerprint verified — unlocking…"
                : L"Tap Fingerprint Unlock on your phone (or use Password/PIN tile)",
            ppwsz);
    default:
        return E_INVALIDARG;
    }
}

IFACEMETHODIMP CPCConnectorCredential::GetBitmapValue(DWORD, HBITMAP* phbmp)
{
    if (!phbmp) return E_INVALIDARG;
    *phbmp = nullptr;
    return E_NOTIMPL;
}

IFACEMETHODIMP CPCConnectorCredential::GetCheckboxValue(DWORD, BOOL*, LPWSTR*) { return E_NOTIMPL; }

IFACEMETHODIMP CPCConnectorCredential::GetSubmitButtonValue(DWORD dwFieldID, DWORD* pdwAdjacentTo)
{
    if (dwFieldID != SFI_SUBMIT_BUTTON || !pdwAdjacentTo) return E_INVALIDARG;
    *pdwAdjacentTo = SFI_SMALL_TEXT;
    return S_OK;
}

IFACEMETHODIMP CPCConnectorCredential::GetComboBoxValueCount(DWORD, DWORD*, DWORD*) { return E_NOTIMPL; }
IFACEMETHODIMP CPCConnectorCredential::GetComboBoxValueAt(DWORD, DWORD, LPWSTR*) { return E_NOTIMPL; }
IFACEMETHODIMP CPCConnectorCredential::SetStringValue(DWORD, LPCWSTR) { return E_NOTIMPL; }
IFACEMETHODIMP CPCConnectorCredential::SetCheckboxValue(DWORD, BOOL) { return E_NOTIMPL; }
IFACEMETHODIMP CPCConnectorCredential::SetComboBoxSelectedValue(DWORD, DWORD) { return E_NOTIMPL; }
IFACEMETHODIMP CPCConnectorCredential::CommandLinkClicked(DWORD) { return E_NOTIMPL; }

IFACEMETHODIMP CPCConnectorCredential::GetSerialization(
    CREDENTIAL_PROVIDER_GET_SERIALIZATION_RESPONSE* pcpgsr,
    CREDENTIAL_PROVIDER_CREDENTIAL_SERIALIZATION* pcpcs,
    LPWSTR* ppwszOptionalStatusText,
    CREDENTIAL_PROVIDER_STATUS_ICON* pcpsiOptionalStatusIcon)
{
    if (!pcpgsr || !pcpcs) return E_INVALIDARG;
    *pcpgsr = CPGSR_NO_CREDENTIAL_NOT_FINISHED;
    if (ppwszOptionalStatusText) *ppwszOptionalStatusText = nullptr;
    if (pcpsiOptionalStatusIcon) *pcpsiOptionalStatusIcon = CPSI_NONE;

    std::wstring domain, user, pass;
    EnterCriticalSection(&_lock);
    if (_hasPendingUnlock)
    {
        domain = _domain;
        user = _user;
        pass = _pass;
        ClearPendingUnlockLocked();
    }
    LeaveCriticalSection(&_lock);

    if (user.empty() || pass.empty())
    {
        if (ppwszOptionalStatusText)
            SHStrDupW(L"Waiting for phone fingerprint…", ppwszOptionalStatusText);
        if (pcpsiOptionalStatusIcon)
            *pcpsiOptionalStatusIcon = CPSI_WARNING;
        return S_OK;
    }

    PWSTR pwzProtectedPass = nullptr;
    HRESULT hr = ProtectIfNecessaryAndCopyPassword(pass.c_str(), _cpus, &pwzProtectedPass);
    SecureClearString(pass);

    if (SUCCEEDED(hr) && pwzProtectedPass)
    {
        KERB_INTERACTIVE_UNLOCK_LOGON kiul;
        hr = KerbInteractiveUnlockLogonInit(
            domain.empty() ? L"." : domain.c_str(),
            user.c_str(),
            pwzProtectedPass,
            _cpus,
            &kiul);

        if (SUCCEEDED(hr))
        {
            BYTE* rgb = nullptr;
            DWORD cb = 0;
            hr = KerbInteractiveUnlockLogonPack(kiul, &rgb, &cb);
            if (SUCCEEDED(hr))
            {
                ULONG ulAuthPackage = 0;
                hr = RetrieveNegotiateAuthPackage(&ulAuthPackage);
                if (SUCCEEDED(hr))
                {
                    pcpcs->ulAuthenticationPackage = ulAuthPackage;
                    pcpcs->clsidCredentialProvider = CLSID_PCConnectorCredProv;
                    pcpcs->cbSerialization = cb;
                    pcpcs->rgbSerialization = rgb;
                    *pcpgsr = CPGSR_RETURN_CREDENTIAL_FINISHED;
                    rgb = nullptr;
                }
                if (rgb)
                {
                    SecureZeroMemory(rgb, cb);
                    CoTaskMemFree(rgb);
                }
            }
        }
        SecureZeroMemory(pwzProtectedPass, (wcslen(pwzProtectedPass) + 1) * sizeof(WCHAR));
        CoTaskMemFree(pwzProtectedPass);
    }

    SecureClearString(domain);
    SecureClearString(user);

    if (FAILED(hr))
    {
        if (ppwszOptionalStatusText)
            SHStrDupW(L"Could not verify unlock credentials — use Password/PIN tile.", ppwszOptionalStatusText);
        if (pcpsiOptionalStatusIcon)
            *pcpsiOptionalStatusIcon = CPSI_ERROR;
    }
    return S_OK;
}

IFACEMETHODIMP CPCConnectorCredential::ReportResult(
    NTSTATUS ntsStatus,
    NTSTATUS,
    LPWSTR* ppwszOptionalStatusText,
    CREDENTIAL_PROVIDER_STATUS_ICON* pcpsiOptionalStatusIcon)
{
    if (ppwszOptionalStatusText) *ppwszOptionalStatusText = nullptr;
    if (pcpsiOptionalStatusIcon) *pcpsiOptionalStatusIcon = CPSI_NONE;
    if (ntsStatus < 0)
    {
        if (ppwszOptionalStatusText)
            SHStrDupW(L"Unlock failed. Check saved Windows password in PC Connector or sign in normally.", ppwszOptionalStatusText);
        if (pcpsiOptionalStatusIcon)
            *pcpsiOptionalStatusIcon = CPSI_ERROR;
    }
    return S_OK;
}

// =========================================================================
// CPCConnectorProvider
// =========================================================================

CPCConnectorProvider::CPCConnectorProvider()
    : _cRef(1),
      _cpus(CPUS_INVALID),
      _pCred(nullptr),
      _pEvents(nullptr),
      _upAdviseContext(0),
      _hStopEvent(nullptr),
      _hPipeThread(nullptr)
{
    InitializeCriticalSection(&_eventsLock);
    _hStopEvent = CreateEventW(nullptr, TRUE, FALSE, nullptr);
    DllAddRef();
}

CPCConnectorProvider::~CPCConnectorProvider()
{
    StopPipeThread();
    if (_pCred) { _pCred->Release(); _pCred = nullptr; }
    EnterCriticalSection(&_eventsLock);
    if (_pEvents) { _pEvents->Release(); _pEvents = nullptr; }
    LeaveCriticalSection(&_eventsLock);
    if (_hStopEvent) { CloseHandle(_hStopEvent); _hStopEvent = nullptr; }
    DeleteCriticalSection(&_eventsLock);
    DllRelease();
}

IFACEMETHODIMP_(ULONG) CPCConnectorProvider::AddRef()
{
    return InterlockedIncrement(&_cRef);
}

IFACEMETHODIMP_(ULONG) CPCConnectorProvider::Release()
{
    LONG cRef = InterlockedDecrement(&_cRef);
    if (!cRef) delete this;
    return cRef;
}

IFACEMETHODIMP CPCConnectorProvider::QueryInterface(REFIID riid, void** ppv)
{
    if (!ppv) return E_INVALIDARG;
    *ppv = nullptr;
    if (riid == __uuidof(IUnknown) || riid == __uuidof(ICredentialProvider))
    {
        *ppv = static_cast<ICredentialProvider*>(this);
        AddRef();
        return S_OK;
    }
    return E_NOINTERFACE;
}

IFACEMETHODIMP CPCConnectorProvider::SetUsageScenario(CREDENTIAL_PROVIDER_USAGE_SCENARIO cpus, DWORD)
{
    if (cpus != CPUS_UNLOCK_WORKSTATION && cpus != CPUS_LOGON)
    {
        return E_NOTIMPL;
    }
    _cpus = cpus;
    if (!_pCred)
    {
        _pCred = new CPCConnectorCredential();
        if (!_pCred) return E_OUTOFMEMORY;
        _pCred->Initialize(_cpus);
    }
    return S_OK;
}

IFACEMETHODIMP CPCConnectorProvider::SetSerialization(const CREDENTIAL_PROVIDER_CREDENTIAL_SERIALIZATION*)
{
    return E_NOTIMPL;
}

IFACEMETHODIMP CPCConnectorProvider::Advise(ICredentialProviderEvents* pcpe, UINT_PTR upAdviseContext)
{
    StopPipeThread();
    EnterCriticalSection(&_eventsLock);
    if (_pEvents) { _pEvents->Release(); _pEvents = nullptr; }
    _pEvents = pcpe;
    if (_pEvents) _pEvents->AddRef();
    _upAdviseContext = upAdviseContext;
    LeaveCriticalSection(&_eventsLock);

    if (_hStopEvent)
    {
        ResetEvent(_hStopEvent);
        _hPipeThread = CreateThread(nullptr, 0, PipeThreadProc, this, 0, nullptr);
    }
    return S_OK;
}

IFACEMETHODIMP CPCConnectorProvider::UnAdvise()
{
    StopPipeThread();
    EnterCriticalSection(&_eventsLock);
    if (_pEvents) { _pEvents->Release(); _pEvents = nullptr; }
    _upAdviseContext = 0;
    LeaveCriticalSection(&_eventsLock);
    return S_OK;
}

void CPCConnectorProvider::StopPipeThread()
{
    if (_hStopEvent) SetEvent(_hStopEvent);
    if (_hPipeThread)
    {
        WaitForSingleObject(_hPipeThread, 1500);
        CloseHandle(_hPipeThread);
        _hPipeThread = nullptr;
    }
}

bool CPCConnectorProvider::TryReadUnlockFrame(HANDLE hPipe)
{
    BYTE magic[4] = {};
    if (!ReadExactPipe(hPipe, magic, 4, _hStopEvent)) return false;
    if (memcmp(magic, kPipeMagic, 4) != 0) return false;

    DWORD lens[3] = {};
    if (!ReadExactPipe(hPipe, lens, sizeof(lens), _hStopEvent)) return false;
    DWORD domainBytes = lens[0];
    DWORD userBytes = lens[1];
    DWORD passBytes = lens[2];
    if (domainBytes > 512 || userBytes == 0 || userBytes > 512 || passBytes == 0 || passBytes > 1024)
        return false;
    if ((domainBytes % 2) != 0 || (userBytes % 2) != 0 || (passBytes % 2) != 0)
        return false;

    std::vector<BYTE> bufDomain(domainBytes + 2, 0);
    std::vector<BYTE> bufUser(userBytes + 2, 0);
    std::vector<BYTE> bufPass(passBytes + 2, 0);

    bool ok = true;
    if (domainBytes > 0) ok = ReadExactPipe(hPipe, bufDomain.data(), domainBytes, _hStopEvent);
    if (ok) ok = ReadExactPipe(hPipe, bufUser.data(), userBytes, _hStopEvent);
    if (ok) ok = ReadExactPipe(hPipe, bufPass.data(), passBytes, _hStopEvent);

    if (ok && _pCred)
    {
        std::wstring domain(reinterpret_cast<const wchar_t*>(bufDomain.data()));
        std::wstring user(reinterpret_cast<const wchar_t*>(bufUser.data()));
        std::wstring pass(reinterpret_cast<const wchar_t*>(bufPass.data()));
        _pCred->SetPendingUnlock(domain, user, pass);
        SecureClearString(pass);

        EnterCriticalSection(&_eventsLock);
        ICredentialProviderEvents* pEvents = _pEvents;
        UINT_PTR ctx = _upAdviseContext;
        if (pEvents) pEvents->AddRef();
        LeaveCriticalSection(&_eventsLock);

        if (pEvents)
        {
            pEvents->CredentialsChanged(ctx);
            pEvents->Release();
        }
    }

    SecureZeroMemory(bufDomain.data(), bufDomain.size());
    SecureZeroMemory(bufUser.data(), bufUser.size());
    SecureZeroMemory(bufPass.data(), bufPass.size());
    return ok;
}

DWORD WINAPI CPCConnectorProvider::PipeThreadProc(LPVOID param)
{
    auto* self = static_cast<CPCConnectorProvider*>(param);
    while (WaitForSingleObject(self->_hStopEvent, 250) == WAIT_TIMEOUT)
    {
        HANDLE hPipe = CreateFileW(
            kUnlockPipeName,
            GENERIC_READ,
            0,
            nullptr,
            OPEN_EXISTING,
            0,
            nullptr);

        if (hPipe == INVALID_HANDLE_VALUE)
        {
            continue;
        }

        // Send/wait for unlock payload while pipe remains open
        self->TryReadUnlockFrame(hPipe);
        CloseHandle(hPipe);
    }
    return 0;
}

IFACEMETHODIMP CPCConnectorProvider::GetFieldDescriptorCount(DWORD* pdwCount)
{
    if (!pdwCount) return E_INVALIDARG;
    *pdwCount = SFI_NUM_FIELDS;
    return S_OK;
}

IFACEMETHODIMP CPCConnectorProvider::GetFieldDescriptorAt(DWORD dwIndex, CREDENTIAL_PROVIDER_FIELD_DESCRIPTOR** ppcpfd)
{
    if (dwIndex >= SFI_NUM_FIELDS || !ppcpfd) return E_INVALIDARG;
    return FieldDescriptorCoAllocCopy(s_rgFieldDescriptors[dwIndex], ppcpfd);
}

IFACEMETHODIMP CPCConnectorProvider::GetCredentialCount(DWORD* pdwCount, DWORD* pdwDefault, BOOL* pbAutoLogonWithDefault)
{
    if (!pdwCount || !pdwDefault || !pbAutoLogonWithDefault) return E_INVALIDARG;
    if (!_pCred)
    {
        *pdwCount = 0;
        *pdwDefault = CREDENTIAL_PROVIDER_NO_DEFAULT;
        *pbAutoLogonWithDefault = FALSE;
        return S_OK;
    }

    *pdwCount = 1;
    bool autoUnlock = _pCred->HasPendingUnlock();
    *pdwDefault = autoUnlock ? 0 : CREDENTIAL_PROVIDER_NO_DEFAULT;
    *pbAutoLogonWithDefault = autoUnlock ? TRUE : FALSE;
    return S_OK;
}

IFACEMETHODIMP CPCConnectorProvider::GetCredentialAt(DWORD dwIndex, ICredentialProviderCredential** ppcpc)
{
    if (dwIndex != 0 || !_pCred || !ppcpc) return E_INVALIDARG;
    return _pCred->QueryInterface(IID_PPV_ARGS(ppcpc));
}
