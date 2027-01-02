import { useEffect, useMemo, useState } from 'react';
import JSZip from 'jszip';
import {
  Check,
  Copy,
  Download,
  FileCode2,
  FolderOpen,
  Lock,
  Moon,
  Search,
  Sun,
} from 'lucide-react';
import { BUILD_ITEMS, type Lang } from './data/projectData';
import logoUrl from '../assets/logo.svg?url';
import { AdminDashboard, VerifyUserPortal } from './components/AdminPortal';
import { ErrorBoundary } from './components/ErrorBoundary';

type Tab = 'files' | 'progress' | 'setup' | 'checklist';

// Load all real generated repository files directly from the workspace
const rawFileLoaders = import.meta.glob<string>(
  [
    '/README.md',
    '/assets/logo.svg',
    '/download/index.html',
    '/download/admin.html',
    '/docs/**/*.md',
    '/.github/workflows/*.yml',
    '/android/**/*',
    '/windows/**/*',
  ],
  {
    query: '?raw',
    import: 'default',
    eager: false,
  }
);

const ALL_PATHS = Object.keys(rawFileLoaders)
  .map((p) => p.replace(/^\//, ''))
  .sort((a, b) => a.localeCompare(b));

const KEYSTORE_CMD = `keytool -genkeypair -v \\
  -keystore pc-connector-release.jks \\
  -alias pc-connector \\
  -keyalg RSA -keysize 2048 -validity 10000

# Base64 text to paste into ANDROID_KEYSTORE_BASE64 secret (Windows PowerShell):
[Convert]::ToBase64String([IO.File]::ReadAllBytes("pc-connector-release.jks")) | Set-Clipboard`;

const GIT_UPLOAD_CMD = `git init
git add .
git commit -m "Initial PC Connector (Items 1-6)"
git branch -M main
git remote add origin https://github.com/YOUR_USERNAME/pc-connector.git
git push -u origin main

# To publish APK + Windows .exe to GitHub Releases:
git tag v1.0.0
git push origin v1.0.0`;

export default function App() {
  const [lang, setLang] = useState<Lang>(() => {
    const saved = localStorage.getItem('pcc_lang');
    return saved === 'en' ? 'en' : 'bn';
  });
  const [dark, setDark] = useState<boolean>(() => {
    const saved = localStorage.getItem('pcc_theme');
    if (saved === 'dark') return true;
    if (saved === 'light') return false;
    return true;
  });
  const [tab, setTab] = useState<Tab>('files');
  const [search, setSearch] = useState('');
  const [selectedPath, setSelectedPath] = useState<string>(
    ALL_PATHS.includes('docs/protocol.md') ? 'docs/protocol.md' : (ALL_PATHS[0] ?? '')
  );
  const [fileContent, setFileContent] = useState<string>('');
  const [loadingFile, setLoadingFile] = useState<boolean>(false);
  const [copiedId, setCopiedId] = useState<string | null>(null);
  const [zipping, setZipping] = useState<boolean>(false);
  const [checkedItems, setCheckedItems] = useState<Record<number, boolean>>(() => {
    try {
      return JSON.parse(localStorage.getItem('pcc_checklist') || '{}');
    } catch {
      return {};
    }
  });
  const [routeMode, setRouteMode] = useState<'hub' | 'admin' | 'verify'>(() => {
    if (typeof window === 'undefined') return 'hub';
    const params = new URLSearchParams(window.location.search);
    if (params.get('verify') === '1') return 'verify';
    if (window.location.hash === '#admin') return 'admin';
    return 'hub';
  });

  useEffect(() => {
    const onHash = () => {
      if (window.location.hash === '#admin') setRouteMode('admin');
      else if (routeMode === 'admin') setRouteMode('hub');
    };
    window.addEventListener('hashchange', onHash);
    return () => window.removeEventListener('hashchange', onHash);
  }, [routeMode]);

  useEffect(() => {
    document.documentElement.classList.toggle('dark', dark);
    localStorage.setItem('pcc_theme', dark ? 'dark' : 'light');
  }, [dark]);

  useEffect(() => {
    localStorage.setItem('pcc_lang', lang);
    document.documentElement.lang = lang;
  }, [lang]);

  useEffect(() => {
    localStorage.setItem('pcc_checklist', JSON.stringify(checkedItems));
  }, [checkedItems]);

  useEffect(() => {
    let active = true;
    const key = `/${selectedPath}`;
    const loader = rawFileLoaders[key];
    if (!loader) {
      setFileContent('');
      return;
    }
    setLoadingFile(true);
    loader()
      .then((content) => {
        if (active) setFileContent(content);
      })
      .catch(() => {
        if (active) setFileContent('');
      })
      .finally(() => {
        if (active) setLoadingFile(false);
      });
    return () => {
      active = false;
    };
  }, [selectedPath]);

  const filteredPaths = useMemo(() => {
    const q = search.trim().toLowerCase();
    if (!q) return ALL_PATHS;
    return ALL_PATHS.filter((p) => p.toLowerCase().includes(q));
  }, [search]);

  const bn = lang === 'bn';

  const copyText = async (text: string, id: string) => {
    try {
      await navigator.clipboard.writeText(text);
      setCopiedId(id);
      setTimeout(() => setCopiedId(null), 1600);
    } catch {
      // Clipboard blocked in restricted browser contexts
    }
  };

  const downloadRepoZip = async () => {
    setZipping(true);
    try {
      const zip = new JSZip();
      for (const relPath of ALL_PATHS) {
        const loader = rawFileLoaders[`/${relPath}`];
        if (!loader) continue;
        const content = await loader();
        zip.file(relPath, content);
      }
      const blob = await zip.generateAsync({ type: 'blob' });
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = 'PC-Connector-Repo.zip';
      document.body.appendChild(a);
      a.click();
      document.body.removeChild(a);
      URL.revokeObjectURL(url);
    } finally {
      setZipping(false);
    }
  };

  const downloadCurrentFile = () => {
    if (!selectedPath) return;
    const blob = new Blob([fileContent], { type: 'text/plain;charset=utf-8' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = selectedPath.split('/').pop() || 'file.txt';
    document.body.appendChild(a);
    a.click();
    document.body.removeChild(a);
    URL.revokeObjectURL(url);
  };

  const doneCount = BUILD_ITEMS.filter((i) => i.status === 'done').length;
  const testedCount = BUILD_ITEMS.filter((i) => checkedItems[i.id]).length;

  if (routeMode === 'verify') {
    const params = new URLSearchParams(window.location.search);
    const plat = params.get('platform');
    const safePlat = plat === 'windows' || plat === 'web' ? plat : 'android';
    return (
      <ErrorBoundary>
        <VerifyUserPortal
          initialName={params.get('name') || ''}
          initialDevice={params.get('device') || 'Android Phone'}
          initialPlatform={safePlat}
          onBack={() => {
            window.history.replaceState({}, '', window.location.pathname);
            setRouteMode('hub');
          }}
        />
      </ErrorBoundary>
    );
  }

  if (routeMode === 'admin') {
    return (
      <ErrorBoundary>
        <AdminDashboard
          onBack={() => {
            window.location.hash = '';
            setRouteMode('hub');
          }}
        />
      </ErrorBoundary>
    );
  }

  return (
    <ErrorBoundary>
    <div className="min-h-screen bg-slate-50 text-slate-900 dark:bg-slate-950 dark:text-slate-100">
      {/* Clean 3-zone Top Bar */}
      <header className="sticky top-0 z-20 border-b border-slate-200 bg-white/95 backdrop-blur dark:border-slate-800 dark:bg-slate-900/95">
        <div className="mx-auto flex h-14 max-w-[1380px] items-center justify-between gap-8 px-5">
          <a
            href="#top"
            onClick={(e) => {
              e.preventDefault();
              setTab('files');
            }}
            className="text-lg font-bold tracking-tight text-slate-900 dark:text-white whitespace-nowrap shrink-0"
          >
            PC Connector
          </a>

          <nav className="hidden md:flex items-center gap-6 text-sm font-medium">
            {([
              ['files', bn ? 'ফাইলসমূহ' : 'Files'],
              ['progress', bn ? 'অগ্রগতি' : 'Progress'],
              ['setup', bn ? 'GitHub ও কী গাইড' : 'Setup Guide'],
              ['checklist', bn ? 'টেস্ট তালিকা' : 'Checklist'],
            ] as const).map(([key, label]) => (
              <button
                key={key}
                type="button"
                onClick={() => setTab(key)}
                className={`whitespace-nowrap shrink-0 border-b-2 py-4 transition-colors ${
                  tab === key
                    ? 'border-sky-600 text-sky-700 dark:border-sky-400 dark:text-sky-400'
                    : 'border-transparent text-slate-600 hover:text-slate-900 dark:text-slate-400 dark:hover:text-slate-100'
                }`}
              >
                {label}
              </button>
            ))}
          </nav>

          <button
            type="button"
            onClick={downloadRepoZip}
            disabled={zipping}
            className="inline-flex items-center gap-2 rounded-lg bg-sky-700 px-4 py-2 text-xs font-semibold text-white transition-colors hover:bg-sky-800 disabled:opacity-60 dark:bg-sky-600 dark:hover:bg-sky-500 whitespace-nowrap shrink-0"
          >
            <Download className="h-3.5 w-3.5" />
            {zipping
              ? bn ? 'তৈরি হচ্ছে…' : 'Zipping…'
              : bn ? 'সম্পূর্ণ ZIP ডাউনলোড' : 'Download ZIP'}
          </button>
        </div>
      </header>

      <main id="top" className="mx-auto max-w-[1380px] px-5 py-6">
        {/* Compact Project Summary + Language / Theme Toolbar */}
        <section className="mb-6 flex flex-col gap-4 border-b border-slate-200 pb-6 md:flex-row md:items-center md:justify-between dark:border-slate-800">
          <div className="flex items-center gap-4">
            <img
              src={logoUrl}
              alt="PC Connector logo"
              width={56}
              height={56}
              className="h-14 w-14 shrink-0 rounded-xl border border-slate-200 dark:border-slate-800"
            />
            <div>
              <h1 className="text-2xl font-bold tracking-tight text-slate-900 dark:text-white text-balance">
                {bn ? 'PC Connector — Android ও Windows 10 প্রজেক্ট' : 'PC Connector — Android & Windows 10 Suite'}
              </h1>
              <p className="mt-1 flex flex-wrap items-center gap-x-2 gap-y-1 text-xs text-slate-600 dark:text-slate-400">
                <span className="tabular-nums">{ALL_PATHS.length} {bn ? 'টি সম্পূর্ণ ফাইল' : 'complete files'}</span>
                <span aria-hidden="true">·</span>
                <span className="tabular-nums">{doneCount}/15 {bn ? 'টি ধাপ সম্পন্ন' : 'items completed'}</span>
                <span aria-hidden="true">·</span>
                <span>{bn ? 'Windows 10 (64-bit) · ১০০% ফ্রি' : 'Windows 10 (64-bit) · 100% Free'}</span>
              </p>
            </div>
          </div>

          <div className="flex flex-wrap items-center gap-2 shrink-0">
            {/* Mobile tab switcher */}
            <div className="flex md:hidden items-center gap-1 rounded-lg bg-slate-200/70 p-1 dark:bg-slate-800">
              {([
                ['files', bn ? 'ফাইল' : 'Files'],
                ['progress', bn ? 'অগ্রগতি' : 'Plan'],
                ['setup', bn ? 'গাইড' : 'Guide'],
                ['checklist', bn ? 'টেস্ট' : 'Test'],
              ] as const).map(([key, label]) => (
                <button
                  key={key}
                  type="button"
                  onClick={() => setTab(key)}
                  className={`rounded-md px-2.5 py-1.5 text-xs font-medium whitespace-nowrap ${
                    tab === key
                      ? 'bg-white text-slate-900 shadow-sm dark:bg-slate-900 dark:text-white'
                      : 'text-slate-600 dark:text-slate-400'
                  }`}
                >
                  {label}
                </button>
              ))}
            </div>

            <div className="flex items-center gap-1 rounded-lg border border-slate-200 bg-white p-1 dark:border-slate-800 dark:bg-slate-900">
              <button
                type="button"
                onClick={() => setLang('bn')}
                className={`rounded-md px-2.5 py-1 text-xs font-medium whitespace-nowrap transition-colors ${
                  lang === 'bn'
                    ? 'bg-slate-900 text-white dark:bg-slate-100 dark:text-slate-900'
                    : 'text-slate-600 hover:text-slate-900 dark:text-slate-400 dark:hover:text-white'
                }`}
              >
                বাংলা
              </button>
              <button
                type="button"
                onClick={() => setLang('en')}
                className={`rounded-md px-2.5 py-1 text-xs font-medium whitespace-nowrap transition-colors ${
                  lang === 'en'
                    ? 'bg-slate-900 text-white dark:bg-slate-100 dark:text-slate-900'
                    : 'text-slate-600 hover:text-slate-900 dark:text-slate-400 dark:hover:text-white'
                }`}
              >
                English
              </button>
            </div>

            <button
              type="button"
              onClick={() => setDark((d) => !d)}
              className="inline-flex items-center gap-1.5 rounded-lg border border-slate-200 bg-white px-3 py-1.5 text-xs font-medium text-slate-700 transition-colors hover:bg-slate-100 dark:border-slate-800 dark:bg-slate-900 dark:text-slate-200 dark:hover:bg-slate-800 whitespace-nowrap"
            >
              {dark ? <Sun className="h-3.5 w-3.5" /> : <Moon className="h-3.5 w-3.5" />}
              {dark ? (bn ? 'হালকা' : 'Light') : (bn ? 'গাঢ়' : 'Dark')}
            </button>
          </div>
        </section>

        {/* Tab 1: Live Repository File Explorer */}
        {tab === 'files' && (
          <div className="grid grid-cols-1 gap-5 lg:grid-cols-[310px_1fr]">
            <aside className="flex flex-col rounded-xl border border-slate-200 bg-white dark:border-slate-800 dark:bg-slate-900">
              <div className="border-b border-slate-200 p-3 dark:border-slate-800">
                <div className="relative">
                  <Search className="pointer-events-none absolute left-2.5 top-2.5 h-3.5 w-3.5 text-slate-400" />
                  <input
                    type="text"
                    value={search}
                    onChange={(e) => setSearch(e.target.value)}
                    placeholder={bn ? 'ফাইল খুঁজুন…' : 'Filter files…'}
                    className="w-full rounded-md border border-slate-200 bg-slate-50 py-1.5 pl-8 pr-3 text-xs text-slate-900 outline-none focus:border-sky-500 dark:border-slate-700 dark:bg-slate-950 dark:text-slate-100"
                  />
                </div>
              </div>
              <div className="max-h-[640px] overflow-y-auto p-2">
                {filteredPaths.map((p) => {
                  const active = p === selectedPath;
                  return (
                    <button
                      key={p}
                      type="button"
                      onClick={() => setSelectedPath(p)}
                      className={`mb-0.5 flex w-full items-center gap-2 rounded-md px-2.5 py-2 text-left font-mono text-[11.5px] transition-colors ${
                        active
                          ? 'bg-sky-50 text-sky-800 font-semibold dark:bg-sky-950/70 dark:text-sky-300'
                          : 'text-slate-700 hover:bg-slate-100 dark:text-slate-300 dark:hover:bg-slate-800'
                      }`}
                    >
                      <FileCode2 className="h-3.5 w-3.5 shrink-0 opacity-70" />
                      <span className="truncate">{p}</span>
                    </button>
                  );
                })}
                {filteredPaths.length === 0 && (
                  <p className="px-3 py-6 text-center text-xs text-slate-500 dark:text-slate-400">
                    {bn ? 'কোনো ফাইল পাওয়া যায়নি।' : 'No matching files.'}
                  </p>
                )}
              </div>
            </aside>

            <section className="flex min-w-0 flex-col rounded-xl border border-slate-200 bg-white dark:border-slate-800 dark:bg-slate-900">
              <div className="flex flex-wrap items-center justify-between gap-3 border-b border-slate-200 px-4 py-3 dark:border-slate-800">
                <div className="flex min-w-0 items-center gap-2">
                  <FolderOpen className="h-4 w-4 shrink-0 text-slate-400" />
                  <span className="truncate font-mono text-xs font-semibold text-slate-800 dark:text-slate-200">
                    {selectedPath}
                  </span>
                </div>
                <div className="flex items-center gap-2 shrink-0">
                  <button
                    type="button"
                    onClick={() => copyText(fileContent, 'file')}
                    className="inline-flex items-center gap-1.5 rounded-md border border-slate-200 bg-slate-50 px-2.5 py-1 text-xs font-medium text-slate-700 hover:bg-slate-100 dark:border-slate-700 dark:bg-slate-800 dark:text-slate-200 dark:hover:bg-slate-700"
                  >
                    {copiedId === 'file' ? <Check className="h-3.5 w-3.5 text-emerald-600" /> : <Copy className="h-3.5 w-3.5" />}
                    {copiedId === 'file' ? (bn ? 'কপি হয়েছে' : 'Copied') : (bn ? 'কপি' : 'Copy')}
                  </button>
                  <button
                    type="button"
                    onClick={downloadCurrentFile}
                    className="inline-flex items-center gap-1.5 rounded-md border border-slate-200 bg-slate-50 px-2.5 py-1 text-xs font-medium text-slate-700 hover:bg-slate-100 dark:border-slate-700 dark:bg-slate-800 dark:text-slate-200 dark:hover:bg-slate-700"
                  >
                    <Download className="h-3.5 w-3.5" />
                    {bn ? 'ডাউনলোড' : 'Save'}
                  </button>
                </div>
              </div>

              <div className="max-h-[640px] overflow-auto bg-slate-50/70 p-4 dark:bg-slate-950">
                {loadingFile ? (
                  <p className="text-xs text-slate-500">{bn ? 'লোড হচ্ছে…' : 'Loading file…'}</p>
                ) : (
                  <pre className="font-mono text-xs leading-relaxed text-slate-800 dark:text-slate-200 whitespace-pre">
                    {fileContent}
                  </pre>
                )}
              </div>
            </section>
          </div>
        )}

        {/* Tab 2: Build Progress (All 15 Items) */}
        {tab === 'progress' && (
          <section className="overflow-hidden rounded-xl border border-slate-200 bg-white dark:border-slate-800 dark:bg-slate-900">
            <div className="overflow-x-auto">
              <table className="w-full text-left text-sm">
                <thead className="border-b border-slate-200 bg-slate-50 text-xs font-semibold text-slate-600 dark:border-slate-800 dark:bg-slate-950 dark:text-slate-400">
                  <tr>
                    <th className="w-12 px-4 py-3">#</th>
                    <th className="px-4 py-3">{bn ? 'ফিচার' : 'Feature'}</th>
                    <th className="px-4 py-3">{bn ? 'বিবরণ' : 'Details'}</th>
                    <th className="w-28 px-4 py-3 text-right">{bn ? 'অবস্থা' : 'Status'}</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-200 dark:divide-slate-800">
                  {BUILD_ITEMS.map((item) => (
                    <tr key={item.id} className="hover:bg-slate-50/70 dark:hover:bg-slate-800/40">
                      <td className="px-4 py-3 font-mono text-xs tabular-nums text-slate-500 dark:text-slate-400">
                        {item.id}
                      </td>
                      <td className="px-4 py-3 font-semibold text-slate-900 dark:text-slate-100">
                        {bn ? item.titleBn : item.titleEn}
                      </td>
                      <td className="px-4 py-3 text-xs text-slate-600 dark:text-slate-400">
                        {bn ? item.detailBn : item.detailEn}
                      </td>
                      <td className="px-4 py-3 text-right text-xs font-semibold whitespace-nowrap">
                        {item.status === 'done' ? (
                          <span className="text-emerald-700 dark:text-emerald-400">
                            {bn ? 'সম্পন্ন' : 'Done'}
                          </span>
                        ) : (
                          <span className="text-slate-500 dark:text-slate-400">
                            {bn ? 'পরবর্তী ধাপ' : 'Next'}
                          </span>
                        )}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </section>
        )}

        {/* Tab 3: Beginner Guide (Signing Key + GitHub Upload + Windows 10) */}
        {tab === 'setup' && (
          <div className="grid grid-cols-1 gap-6 lg:grid-cols-2">
            <section className="rounded-xl border border-slate-200 bg-white p-6 dark:border-slate-800 dark:bg-slate-900">
              <h2 className="text-lg font-bold text-slate-900 dark:text-white">
                {bn ? '১. ফ্রি Android রিলিজ সাইনিং কী তৈরি করুন' : '1. Create a Free Android Release Signing Key'}
              </h2>
              <p className="mt-2 text-sm text-slate-600 dark:text-slate-400">
                {bn
                  ? 'একবার এই কী তৈরি করে GitHub Secrets-এ সেভ করলে প্রতিবার আপডেটের সময় একই APK দিয়ে ফোন আপডেট হবে। ফ্রি Java JDK থাকলে নিচের কমান্ডটি চালান:'
                  : 'Create one fixed release key once so future APKs update cleanly over old installs. Run this command with free Java JDK:'}
              </p>
              <div className="mt-4 overflow-x-auto rounded-lg border border-slate-200 bg-slate-50 p-4 dark:border-slate-800 dark:bg-slate-950">
                <pre className="font-mono text-xs text-slate-800 dark:text-slate-200">{KEYSTORE_CMD}</pre>
              </div>
              <button
                type="button"
                onClick={() => copyText(KEYSTORE_CMD, 'keystore')}
                className="mt-3 inline-flex items-center gap-1.5 rounded-md border border-slate-200 bg-white px-3 py-1.5 text-xs font-medium text-slate-700 hover:bg-slate-100 dark:border-slate-700 dark:bg-slate-800 dark:text-slate-200"
              >
                {copiedId === 'keystore' ? <Check className="h-3.5 w-3.5 text-emerald-600" /> : <Copy className="h-3.5 w-3.5" />}
                {copiedId === 'keystore' ? (bn ? 'কপি হয়েছে' : 'Copied') : (bn ? 'কমান্ড কপি করুন' : 'Copy Command')}
              </button>

              <p className="mt-5 text-sm font-semibold text-slate-900 dark:text-white">
                {bn ? 'GitHub Secrets-এর ৪টি নাম:' : '4 Required GitHub Secrets:'}
              </p>
              <ul className="mt-2 space-y-1 font-mono text-xs text-slate-700 dark:text-slate-300">
                <li>ANDROID_KEYSTORE_BASE64</li>
                <li>ANDROID_KEYSTORE_PASSWORD</li>
                <li>ANDROID_KEY_ALIAS (pc-connector)</li>
                <li>ANDROID_KEY_PASSWORD</li>
              </ul>
              <p className="mt-3 text-xs text-slate-500 dark:text-slate-400">
                {bn
                  ? 'নোট: শুরুতে Secrets না দিলেও GitHub Actions টেস্ট করার জন্য debug-signed APK তৈরি করে দেবে।'
                  : 'Note: Even before adding Secrets, the workflow warns and builds a debug-signed APK so you can test right away.'}
              </p>
            </section>

            <section className="rounded-xl border border-slate-200 bg-white p-6 dark:border-slate-800 dark:bg-slate-900">
              <h2 className="text-lg font-bold text-slate-900 dark:text-white">
                {bn ? '২. GitHub-এ আপলোড ও APK / .exe ডাউনলোড' : '2. Push to GitHub & Download APK / .exe'}
              </h2>
              <p className="mt-2 text-sm text-slate-600 dark:text-slate-400">
                {bn
                  ? 'উপরের "সম্পূর্ণ ZIP ডাউনলোড" বাটনে ক্লিক করে ফাইলগুলো আনজিপ করুন, তারপর নিচের কমান্ড দিয়ে আপনার GitHub রিপোজিটরিতে পুশ করুন:'
                  : 'Click "Download ZIP" above, extract the folder, then push it to your GitHub repository:'}
              </p>
              <div className="mt-4 overflow-x-auto rounded-lg border border-slate-200 bg-slate-50 p-4 dark:border-slate-800 dark:bg-slate-950">
                <pre className="font-mono text-xs text-slate-800 dark:text-slate-200">{GIT_UPLOAD_CMD}</pre>
              </div>
              <button
                type="button"
                onClick={() => copyText(GIT_UPLOAD_CMD, 'git')}
                className="mt-3 inline-flex items-center gap-1.5 rounded-md border border-slate-200 bg-white px-3 py-1.5 text-xs font-medium text-slate-700 hover:bg-slate-100 dark:border-slate-700 dark:bg-slate-800 dark:text-slate-200"
              >
                {copiedId === 'git' ? <Check className="h-3.5 w-3.5 text-emerald-600" /> : <Copy className="h-3.5 w-3.5" />}
                {copiedId === 'git' ? (bn ? 'কপি হয়েছে' : 'Copied') : (bn ? 'কমান্ড কপি করুন' : 'Copy Command')}
              </button>

              <h3 className="mt-6 text-sm font-semibold text-slate-900 dark:text-white">
                {bn ? '৩. ইনস্টল ও চালানোর নিয়ম' : '3. Install & First Run'}
              </h3>
              <ol className="mt-2 list-decimal space-y-1.5 pl-5 text-xs text-slate-600 dark:text-slate-400">
                <li>{bn ? 'GitHub → Releases → PCConnector.apk ফোনে ও PCConnector-Setup-x64.exe Windows 10 ল্যাপটপে ডাউনলোড করুন।' : 'From GitHub Releases, download PCConnector.apk to Android and PCConnector-Setup-x64.exe to Windows 10.'}</li>
                <li>{bn ? 'ইনস্টলারটি স্বয়ংক্রিয়ভাবে Windows Firewall-এ পোর্ট 45820 (UDP) এবং 45821 (TCP) খুলে দেবে।' : 'The installer automatically adds Windows Firewall rules for UDP 45820 and TCP 45821.'}</li>
                <li>{bn ? 'দুই ডিভাইস একই Wi-Fi, Hotspot অথবা USB Tethering-এ যুক্ত করে ফোনে Connect চাপুন।' : 'Put both devices on the same Wi-Fi, hotspot, or USB tethering and tap Connect on the phone.'}</li>
              </ol>
            </section>
          </div>
        )}

        {/* Tab 4: Persistent Windows 10 Test Checklist */}
        {tab === 'checklist' && (
          <section className="rounded-xl border border-slate-200 bg-white p-6 dark:border-slate-800 dark:bg-slate-900">
            <div className="mb-4 flex items-center justify-between gap-4 border-b border-slate-200 pb-4 dark:border-slate-800">
              <div>
                <h2 className="text-lg font-bold text-slate-900 dark:text-white">
                  {bn ? 'Windows 10 ও Android টেস্ট চেকলিস্ট' : 'Windows 10 & Android Test Checklist'}
                </h2>
                <p className="text-xs text-slate-500 dark:text-slate-400 tabular-nums">
                  {testedCount}/{BUILD_ITEMS.length} {bn ? 'টি পরীক্ষা চিহ্নিত হয়েছে (ব্রাউজারে সেভ থাকে)' : 'verified (saved locally in browser)'}
                </p>
              </div>
              <button
                type="button"
                onClick={() => setCheckedItems({})}
                className="rounded-md border border-slate-200 px-3 py-1.5 text-xs font-medium text-slate-600 hover:bg-slate-100 dark:border-slate-700 dark:text-slate-300 dark:hover:bg-slate-800"
              >
                {bn ? 'রিসেট' : 'Reset'}
              </button>
            </div>
            <div className="divide-y divide-slate-200 dark:divide-slate-800">
              {BUILD_ITEMS.map((item) => (
                <label
                  key={item.id}
                  className="flex cursor-pointer items-start gap-3 py-3 hover:bg-slate-50/70 dark:hover:bg-slate-800/30"
                >
                  <input
                    type="checkbox"
                    checked={Boolean(checkedItems[item.id])}
                    onChange={(e) =>
                      setCheckedItems((prev) => ({ ...prev, [item.id]: e.target.checked }))
                    }
                    className="mt-0.5 h-4 w-4 rounded border-slate-300 accent-sky-600"
                  />
                  <div className="min-w-0 flex-1">
                    <p className="text-sm font-medium text-slate-900 dark:text-slate-100">
                      {item.id}. {bn ? item.titleBn : item.titleEn}
                    </p>
                    <p className="mt-0.5 text-xs text-slate-500 dark:text-slate-400">
                      {bn ? item.testBn : item.testEn}
                    </p>
                  </div>
                </label>
              ))}
            </div>
          </section>
        )}
      </main>
      <footer className="mx-auto max-w-[1380px] px-5 pb-6 flex items-center justify-between text-[11px] text-slate-500 dark:text-slate-500">
        <span>© ২০২৭ সাইয়েদ আহম্মদ (Saied Ahammad) — দোয়ার দরখাস্ত</span>
        <button
          type="button"
          onClick={() => {
            window.location.hash = '#admin';
            setRouteMode('admin');
          }}
          title="Admin"
          className="inline-flex items-center gap-1 opacity-40 hover:opacity-100 transition-opacity"
        >
          <Lock className="h-3 w-3" />
        </button>
      </footer>
    </div>
    </ErrorBoundary>
  );
}
