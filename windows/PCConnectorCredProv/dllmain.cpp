#include "guid.h"
#include "CredProv.h"
#include <shlwapi.h>
#include <string>

#pragma comment(lib, "Advapi32.lib")
#pragma comment(lib, "Ole32.lib")

static HINSTANCE g_hInst = nullptr;
static LONG g_cRef = 0;

void DllAddRef() { InterlockedIncrement(&g_cRef); }
void DllRelease() { InterlockedDecrement(&g_cRef); }

class CClassFactory : public IClassFactory
{
public:
    CClassFactory() : _cRef(1) { DllAddRef(); }

    IFACEMETHODIMP_(ULONG) AddRef() override { return InterlockedIncrement(&_cRef); }
    IFACEMETHODIMP_(ULONG) Release() override
    {
        LONG c = InterlockedDecrement(&_cRef);
        if (!c) delete this;
        return c;
    }

    IFACEMETHODIMP QueryInterface(REFIID riid, void** ppv) override
    {
        if (!ppv) return E_INVALIDARG;
        *ppv = nullptr;
        if (riid == __uuidof(IUnknown) || riid == __uuidof(IClassFactory))
        {
            *ppv = static_cast<IClassFactory*>(this);
            AddRef();
            return S_OK;
        }
        return E_NOINTERFACE;
    }

    IFACEMETHODIMP CreateInstance(IUnknown* pUnkOuter, REFIID riid, void** ppv) override
    {
        if (!ppv) return E_INVALIDARG;
        *ppv = nullptr;
        if (pUnkOuter) return CLASS_E_NOAGGREGATION;
        auto* pProvider = new CPCConnectorProvider();
        if (!pProvider) return E_OUTOFMEMORY;
        HRESULT hr = pProvider->QueryInterface(riid, ppv);
        pProvider->Release();
        return hr;
    }

    IFACEMETHODIMP LockServer(BOOL bLock) override
    {
        if (bLock) DllAddRef();
        else DllRelease();
        return S_OK;
    }

private:
    virtual ~CClassFactory() { DllRelease(); }
    LONG _cRef;
};

static HRESULT SetRegString(HKEY hRoot, const wchar_t* subKey, const wchar_t* valueName, const wchar_t* data)
{
    HKEY hKey = nullptr;
    LONG res = RegCreateKeyExW(hRoot, subKey, 0, nullptr, REG_OPTION_NON_VOLATILE, KEY_WRITE, nullptr, &hKey, nullptr);
    if (res != ERROR_SUCCESS) return HRESULT_FROM_WIN32(res);
    DWORD cb = static_cast<DWORD>((wcslen(data) + 1) * sizeof(wchar_t));
    res = RegSetValueExW(hKey, valueName, 0, REG_SZ, reinterpret_cast<const BYTE*>(data), cb);
    RegCloseKey(hKey);
    return HRESULT_FROM_WIN32(res);
}

BOOL APIENTRY DllMain(HINSTANCE hInstance, DWORD dwReason, LPVOID)
{
    if (dwReason == DLL_PROCESS_ATTACH)
    {
        g_hInst = hInstance;
        DisableThreadLibraryCalls(hInstance);
    }
    return TRUE;
}

STDAPI DllCanUnloadNow()
{
    return (g_cRef == 0) ? S_OK : S_FALSE;
}

STDAPI DllGetClassObject(REFCLSID rclsid, REFIID riid, void** ppv)
{
    if (!ppv) return E_INVALIDARG;
    *ppv = nullptr;
    if (rclsid != CLSID_PCConnectorCredProv) return CLASS_E_CLASSNOTAVAILABLE;
    auto* pFactory = new CClassFactory();
    if (!pFactory) return E_OUTOFMEMORY;
    HRESULT hr = pFactory->QueryInterface(riid, ppv);
    pFactory->Release();
    return hr;
}

STDAPI DllRegisterServer()
{
    wchar_t szModule[MAX_PATH] = {};
    if (!GetModuleFileNameW(g_hInst, szModule, MAX_PATH))
        return HRESULT_FROM_WIN32(GetLastError());

    std::wstring clsidKey = std::wstring(L"SOFTWARE\\Classes\\CLSID\\") + kCredProvClsidStr;
    std::wstring inprocKey = clsidKey + L"\\InprocServer32";
    std::wstring provKey = std::wstring(L"SOFTWARE\\Microsoft\\Windows\\CurrentVersion\\Authentication\\Credential Providers\\") + kCredProvClsidStr;

    HRESULT hr = SetRegString(HKEY_LOCAL_MACHINE, clsidKey.c_str(), nullptr, kCredProvFriendlyName);
    if (SUCCEEDED(hr)) hr = SetRegString(HKEY_LOCAL_MACHINE, inprocKey.c_str(), nullptr, szModule);
    if (SUCCEEDED(hr)) hr = SetRegString(HKEY_LOCAL_MACHINE, inprocKey.c_str(), L"ThreadingModel", L"Apartment");
    if (SUCCEEDED(hr)) hr = SetRegString(HKEY_LOCAL_MACHINE, provKey.c_str(), nullptr, kCredProvFriendlyName);
    return hr;
}

STDAPI DllUnregisterServer()
{
    std::wstring provKey = std::wstring(L"SOFTWARE\\Microsoft\\Windows\\CurrentVersion\\Authentication\\Credential Providers\\") + kCredProvClsidStr;
    std::wstring inprocKey = std::wstring(L"SOFTWARE\\Classes\\CLSID\\") + kCredProvClsidStr + L"\\InprocServer32";
    std::wstring clsidKey = std::wstring(L"SOFTWARE\\Classes\\CLSID\\") + kCredProvClsidStr;

    RegDeleteKeyW(HKEY_LOCAL_MACHINE, provKey.c_str());
    RegDeleteKeyW(HKEY_LOCAL_MACHINE, inprocKey.c_str());
    RegDeleteKeyW(HKEY_LOCAL_MACHINE, clsidKey.c_str());
    return S_OK;
}
