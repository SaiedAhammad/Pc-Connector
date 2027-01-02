#include "helpers.h"
#include <stdlib.h>
#include <cstring>

#pragma comment(lib, "Secur32.lib")
#pragma comment(lib, "Credui.lib")
#pragma comment(lib, "Shlwapi.lib")

static HRESULT UnicodeStringInitWithString(
    _In_ PCWSTR pwz,
    _Out_ UNICODE_STRING* pus)
{
    if (!pwz || !pus) return E_INVALIDARG;
    size_t cch = wcslen(pwz);
    if (cch > 32766) return E_INVALIDARG;
    USHORT cb = static_cast<USHORT>(cch * sizeof(WCHAR));
    pus->Length = cb;
    pus->MaximumLength = cb + sizeof(WCHAR);
    pus->Buffer = const_cast<PWSTR>(pwz);
    return S_OK;
}

static void UnicodeStringPackedUnicodeStringCopy(
    _In_ const UNICODE_STRING& rus,
    _In_ BYTE* pBuffer,
    _In_ BYTE* pEnd,
    _Inout_ BYTE** ppCursor,
    _Out_ UNICODE_STRING* pusOut)
{
    pusOut->Length = rus.Length;
    pusOut->MaximumLength = rus.Length;
    if (rus.Length == 0 || !rus.Buffer)
    {
        pusOut->Buffer = nullptr;
        return;
    }
    BYTE* pDest = *ppCursor;
    if (pDest + rus.Length <= pEnd)
    {
        CopyMemory(pDest, rus.Buffer, rus.Length);
        pusOut->Buffer = reinterpret_cast<PWSTR>(pDest - pBuffer);
        *ppCursor = pDest + rus.Length;
    }
    else
    {
        pusOut->Length = 0;
        pusOut->MaximumLength = 0;
        pusOut->Buffer = nullptr;
    }
}

HRESULT RetrieveNegotiateAuthPackage(_Out_ ULONG* pulAuthPackage)
{
    if (!pulAuthPackage) return E_INVALIDARG;
    *pulAuthPackage = 0;

    HANDLE hLsa = nullptr;
    NTSTATUS status = LsaConnectUntrusted(&hLsa);
    if (status < 0 || !hLsa)
    {
        return HRESULT_FROM_NT(status);
    }

    char szName[] = "Negotiate";
    LSA_STRING lsaName;
    lsaName.Buffer = szName;
    lsaName.Length = static_cast<USHORT>(strlen(szName));
    lsaName.MaximumLength = lsaName.Length;

    status = LsaLookupAuthenticationPackage(hLsa, &lsaName, pulAuthPackage);
    LsaDeregisterLogonProcess(hLsa);
    return status >= 0 ? S_OK : HRESULT_FROM_NT(status);
}

HRESULT ProtectIfNecessaryAndCopyPassword(
    _In_ PCWSTR pwzPassword,
    _In_ CREDENTIAL_PROVIDER_USAGE_SCENARIO cpus,
    _Outptr_ PWSTR* ppwzProtectedPassword)
{
    *ppwzProtectedPassword = nullptr;
    if (!pwzPassword) return E_INVALIDARG;

    if (cpus == CPUS_LOGON || cpus == CPUS_UNLOCK_WORKSTATION)
    {
        DWORD cchOut = 0;
        CRED_PROTECTION_TYPE protectionType = CredUnprotected;
        BOOL isProtected = CredIsProtectedW(const_cast<PWSTR>(pwzPassword), &protectionType);
        if (!isProtected || protectionType == CredUnprotected)
        {
            if (CredProtectW(FALSE, const_cast<PWSTR>(pwzPassword), static_cast<DWORD>(wcslen(pwzPassword) + 1), nullptr, &cchOut, &protectionType) == FALSE &&
                GetLastError() == ERROR_INSUFFICIENT_BUFFER && cchOut > 0)
            {
                PWSTR pwzBuf = static_cast<PWSTR>(CoTaskMemAlloc(cchOut * sizeof(WCHAR)));
                if (!pwzBuf) return E_OUTOFMEMORY;
                if (CredProtectW(FALSE, const_cast<PWSTR>(pwzPassword), static_cast<DWORD>(wcslen(pwzPassword) + 1), pwzBuf, &cchOut, &protectionType))
                {
                    *ppwzProtectedPassword = pwzBuf;
                    return S_OK;
                }
                SecureZeroMemory(pwzBuf, cchOut * sizeof(WCHAR));
                CoTaskMemFree(pwzBuf);
            }
        }
    }

    return SHStrDupW(pwzPassword, ppwzProtectedPassword);
}

HRESULT KerbInteractiveUnlockLogonInit(
    _In_ PCWSTR pwzDomain,
    _In_ PCWSTR pwzUsername,
    _In_ PCWSTR pwzPassword,
    _In_ CREDENTIAL_PROVIDER_USAGE_SCENARIO cpus,
    _Out_ KERB_INTERACTIVE_UNLOCK_LOGON* pkiul)
{
    if (!pkiul) return E_INVALIDARG;
    ZeroMemory(pkiul, sizeof(*pkiul));

    HRESULT hr = UnicodeStringInitWithString(pwzDomain ? pwzDomain : L"", &pkiul->Logon.LogonDomainName);
    if (SUCCEEDED(hr))
        hr = UnicodeStringInitWithString(pwzUsername ? pwzUsername : L"", &pkiul->Logon.UserName);
    if (SUCCEEDED(hr))
        hr = UnicodeStringInitWithString(pwzPassword ? pwzPassword : L"", &pkiul->Logon.Password);

    if (SUCCEEDED(hr))
    {
        pkiul->Logon.MessageType = (cpus == CPUS_UNLOCK_WORKSTATION)
            ? KerbWorkstationUnlockLogon
            : KerbInteractiveLogon;
    }
    return hr;
}

HRESULT KerbInteractiveUnlockLogonPack(
    _In_ const KERB_INTERACTIVE_UNLOCK_LOGON& rkiulIn,
    _Outptr_result_bytebuffer_(*pcb) BYTE** prgb,
    _Out_ DWORD* pcb)
{
    *prgb = nullptr;
    *pcb = 0;

    DWORD cb = sizeof(KERB_INTERACTIVE_UNLOCK_LOGON)
        + rkiulIn.Logon.LogonDomainName.Length
        + rkiulIn.Logon.UserName.Length
        + rkiulIn.Logon.Password.Length;

    BYTE* pBuffer = static_cast<BYTE*>(CoTaskMemAlloc(cb));
    if (!pBuffer) return E_OUTOFMEMORY;
    ZeroMemory(pBuffer, cb);

    auto* pkiulOut = reinterpret_cast<KERB_INTERACTIVE_UNLOCK_LOGON*>(pBuffer);
    pkiulOut->Logon.MessageType = rkiulIn.Logon.MessageType;
    pkiulOut->LogonId = rkiulIn.LogonId;

    BYTE* pCursor = pBuffer + sizeof(KERB_INTERACTIVE_UNLOCK_LOGON);
    BYTE* pEnd = pBuffer + cb;

    UnicodeStringPackedUnicodeStringCopy(rkiulIn.Logon.LogonDomainName, pBuffer, pEnd, &pCursor, &pkiulOut->Logon.LogonDomainName);
    UnicodeStringPackedUnicodeStringCopy(rkiulIn.Logon.UserName, pBuffer, pEnd, &pCursor, &pkiulOut->Logon.UserName);
    UnicodeStringPackedUnicodeStringCopy(rkiulIn.Logon.Password, pBuffer, pEnd, &pCursor, &pkiulOut->Logon.Password);

    *prgb = pBuffer;
    *pcb = cb;
    return S_OK;
}

HRESULT FieldDescriptorCoAllocCopy(
    _In_ const CREDENTIAL_PROVIDER_FIELD_DESCRIPTOR& rcpfd,
    _Outptr_ CREDENTIAL_PROVIDER_FIELD_DESCRIPTOR** ppcpfd)
{
    if (!ppcpfd) return E_INVALIDARG;
    *ppcpfd = nullptr;

    auto* p = static_cast<CREDENTIAL_PROVIDER_FIELD_DESCRIPTOR*>(CoTaskMemAlloc(sizeof(CREDENTIAL_PROVIDER_FIELD_DESCRIPTOR)));
    if (!p) return E_OUTOFMEMORY;
    ZeroMemory(p, sizeof(*p));
    p->dwFieldID = rcpfd.dwFieldID;
    p->cpft = rcpfd.cpft;
    p->guidFieldType = rcpfd.guidFieldType;

    HRESULT hr = S_OK;
    if (rcpfd.pszLabel)
    {
        hr = SHStrDupW(rcpfd.pszLabel, &p->pszLabel);
    }
    if (FAILED(hr))
    {
        CoTaskMemFree(p);
        return hr;
    }
    *ppcpfd = p;
    return S_OK;
}
