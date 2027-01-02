#pragma once
#include <windows.h>

// {8F4E3B2A-7C1D-4E9B-9A2F-5C6D7E8F9012}
static const CLSID CLSID_PCConnectorCredProv = {
    0x8f4e3b2a, 0x7c1d, 0x4e9b, { 0x9a, 0x2f, 0x5c, 0x6d, 0x7e, 0x8f, 0x90, 0x12 }
};

static const wchar_t* kCredProvClsidStr = L"{8F4E3B2A-7C1D-4E9B-9A2F-5C6D7E8F9012}";
static const wchar_t* kCredProvFriendlyName = L"PC Connector Fingerprint";
static const wchar_t* kUnlockPipeName = L"\\\\.\\pipe\\PCConnectorUnlockPipe";
static const BYTE kPipeMagic[4] = { 'P', 'C', 'U', 'N' };

void DllAddRef();
void DllRelease();
