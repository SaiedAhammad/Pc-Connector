import { useEffect, useState } from 'react';
import {
  onAuthStateChanged,
  signInWithPopup,
  signOut,
  type User,
} from 'firebase/auth';
import {
  collection,
  deleteDoc,
  doc,
  getDoc,
  limit,
  onSnapshot,
  orderBy,
  serverTimestamp,
  setDoc,
  updateDoc,
  type Timestamp,
} from 'firebase/firestore';
import {
  ArrowLeft,
  Ban,
  CheckCircle2,
  LogOut,
  ShieldCheck,
  Trash2,
  Users,
} from 'lucide-react';
import {
  ADMIN_EMAIL,
  auth,
  db,
  googleProvider,
  handleFirestoreError,
  OperationType,
} from '../lib/firebase';

export interface AppUserRecord {
  id: string;
  ownerUid: string;
  email: string;
  displayName: string;
  deviceModel: string;
  platform: 'android' | 'windows' | 'web';
  appVersion?: string;
  status: 'active' | 'banned';
  createdAt?: Timestamp | null;
  lastSeenAt?: Timestamp | null;
  sourceCol?: 'users' | 'app_checkins';
  emailHash?: string;
  userDocId?: string;
}

const MAX_NAME = 120;
const MAX_EMAIL = 200;
const MAX_DEVICE = 120;
const FB_PROFILE_URL = 'https://www.facebook.com/share/1AKvbgzx3H/';
const FB_PAGE_URL = 'https://www.facebook.com/share/1KgcxK3xbc/';

async function sha256Hex(text: string): Promise<string> {
  const data = new TextEncoder().encode(text.trim().toLowerCase());
  const buf = await crypto.subtle.digest('SHA-256', data);
  return Array.from(new Uint8Array(buf))
    .map((b) => b.toString(16).padStart(2, '0'))
    .join('');
}

export function VerifyUserPortal({
  initialName,
  initialDevice,
  initialPlatform,
  onBack,
}: {
  initialName: string;
  initialDevice: string;
  initialPlatform: 'android' | 'windows' | 'web';
  onBack: () => void;
}) {
  const [user, setUser] = useState<User | null>(null);
  const [authReady, setAuthReady] = useState(false);
  const [fullName, setFullName] = useState(initialName.slice(0, MAX_NAME));
  const [deviceModel, setDeviceModel] = useState(initialDevice.slice(0, MAX_DEVICE) || 'Android Phone');
  const [status, setStatus] = useState<'idle' | 'active' | 'banned' | 'error'>('idle');
  const [errorMsg, setErrorMsg] = useState('');
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    return onAuthStateChanged(auth, (u) => {
      setUser(u);
      setAuthReady(true);
      if (u?.displayName && !initialName) {
        setFullName(u.displayName.slice(0, MAX_NAME));
      }
    });
  }, [initialName]);

  const handleSignIn = async () => {
    setErrorMsg('');
    try {
      await signInWithPopup(auth, googleProvider);
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : 'Google লগইন করা যায়নি।');
    }
  };

  const handleConfirmAccount = async () => {
    if (!user || !user.email) return;
    const cleanName = fullName.trim().slice(0, MAX_NAME);
    const cleanDevice = deviceModel.trim().slice(0, MAX_DEVICE);
    const cleanEmail = user.email.trim().slice(0, MAX_EMAIL);
    if (!cleanName) {
      setErrorMsg('অনুগ্রহ করে আপনার সঠিক নাম লিখুন।');
      return;
    }

    setBusy(true);
    setErrorMsg('');
    const userRef = doc(db, 'users', user.uid);
    try {
      const snap = await getDoc(userRef);
      if (snap.exists()) {
        const data = snap.data();
        if (data.status === 'banned') {
          setStatus('banned');
          return;
        }
        await updateDoc(userRef, {
          displayName: cleanName,
          deviceModel: cleanDevice,
          platform: initialPlatform,
          lastSeenAt: serverTimestamp(),
        });
        setStatus('active');
      } else {
        await setDoc(userRef, {
          ownerUid: user.uid,
          email: cleanEmail,
          displayName: cleanName,
          deviceModel: cleanDevice,
          platform: initialPlatform,
          status: 'active',
          createdAt: serverTimestamp(),
          lastSeenAt: serverTimestamp(),
        });
        setStatus('active');
      }
    } catch (err) {
      setStatus('error');
      handleFirestoreError(err, OperationType.WRITE, `users/${user.uid}`);
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="min-h-screen flex items-center justify-center bg-slate-950 text-slate-100 p-5">
      <div className="w-full max-w-md rounded-2xl border border-sky-500/30 bg-slate-900 p-6 space-y-4">
        <h1 className="text-xl font-bold text-white">PC Connector — অ্যাকাউন্ট লগইন</h1>
        <p className="text-xs text-slate-400">
          আপনার Gmail এবং সঠিক নাম নিশ্চিত করুন—এটি শুধু অ্যাডমিন নিরাপত্তা তালিকায় সংরক্ষিত থাকে।
        </p>

        {!authReady ? (
          <p className="text-xs text-slate-400">যাচাই হচ্ছে…</p>
        ) : !user ? (
          <button
            type="button"
            onClick={handleSignIn}
            className="w-full rounded-xl bg-sky-600 px-4 py-3 text-sm font-semibold text-white hover:bg-sky-500"
          >
            Google (Gmail) দিয়ে লগইন করুন
          </button>
        ) : status === 'banned' ? (
          <div className="rounded-xl border border-rose-500/40 bg-rose-950/40 p-4 text-sm text-rose-200 space-y-3">
            <div className="flex items-center gap-2 font-bold text-rose-300">
              <Ban className="h-4 w-4" />
              আপনাকে নিষিদ্ধ (ব্যান) করা হয়েছে
            </div>
            <p className="text-xs leading-relaxed">
              অ্যাডমিন আপনার অ্যাকাউন্ট ({user.email}) নিষিদ্ধ করেছেন। অ্যাপটি আবার ব্যবহার করতে চাইলে নিচের Facebook / Messenger লিংকে মেসেজ দিন।
            </p>
            <div className="flex flex-wrap gap-2">
              <a
                href={FB_PROFILE_URL}
                target="_blank"
                rel="noopener noreferrer"
                className="rounded-lg bg-sky-600 px-3 py-1.5 text-xs font-semibold text-white hover:bg-sky-500"
              >
                Facebook আইডি / Messenger
              </a>
              <a
                href={FB_PAGE_URL}
                target="_blank"
                rel="noopener noreferrer"
                className="rounded-lg border border-sky-500/40 px-3 py-1.5 text-xs font-semibold text-sky-200 hover:bg-sky-900/40"
              >
                Facebook পেজ
              </a>
            </div>
          </div>
        ) : status === 'active' ? (
          <div className="rounded-xl border border-emerald-500/40 bg-emerald-950/40 p-4 text-sm text-emerald-200 space-y-2">
            <div className="flex items-center gap-2 font-bold text-emerald-300">
              <CheckCircle2 className="h-4 w-4" />
              লগইন সম্পন্ন হয়েছে!
            </div>
            <p className="text-xs">আপনার অ্যাকাউন্ট ({user.email}) সক্রিয় আছে। এখন অ্যাপে ফিরে গিয়ে ব্যবহার করুন।</p>
          </div>
        ) : (
          <div className="space-y-3">
            <div className="rounded-lg bg-slate-950 px-3 py-2 text-xs text-sky-300 font-mono">
              {user.email}
            </div>
            <div>
              <label className="block text-xs text-slate-300 mb-1">আপনার সঠিক নাম</label>
              <input
                type="text"
                value={fullName}
                onChange={(e) => setFullName(e.target.value)}
                maxLength={MAX_NAME}
                placeholder="যেমন: সাইয়েদ আহম্মদ"
                className="w-full rounded-lg border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white outline-none focus:border-sky-500"
              />
            </div>
            <div>
              <label className="block text-xs text-slate-300 mb-1">ডিভাইস</label>
              <input
                type="text"
                value={deviceModel}
                onChange={(e) => setDeviceModel(e.target.value)}
                maxLength={MAX_DEVICE}
                className="w-full rounded-lg border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white outline-none focus:border-sky-500"
              />
            </div>
            <button
              type="button"
              disabled={busy}
              onClick={handleConfirmAccount}
              className="w-full rounded-xl bg-sky-600 px-4 py-2.5 text-sm font-semibold text-white hover:bg-sky-500 disabled:opacity-60"
            >
              {busy ? 'সেভ হচ্ছে…' : 'অ্যাড / লগইন কনফার্ম করুন'}
            </button>
          </div>
        )}

        {errorMsg && <p className="text-xs text-rose-400">{errorMsg}</p>}

        <button
          type="button"
          onClick={onBack}
          className="inline-flex items-center gap-1.5 text-xs text-slate-400 hover:text-white"
        >
          <ArrowLeft className="h-3.5 w-3.5" />
          ফিরে যান
        </button>
      </div>
    </div>
  );
}

export function AdminDashboard({ onBack }: { onBack: () => void }) {
  const [user, setUser] = useState<User | null>(null);
  const [authReady, setAuthReady] = useState(false);
  const [records, setRecords] = useState<AppUserRecord[]>([]);
  const [loading, setLoading] = useState(false);
  const [errorMsg, setErrorMsg] = useState('');

  useEffect(() => {
    return onAuthStateChanged(auth, (u) => {
      setUser(u);
      setAuthReady(true);
    });
  }, []);

  const isOwner =
    Boolean(user?.emailVerified) &&
    user?.email?.toLowerCase() === ADMIN_EMAIL.toLowerCase();

  useEffect(() => {
    if (!authReady || !isOwner) return;
    setLoading(true);
    let webDocs: AppUserRecord[] = [];
    let checkinDocs: AppUserRecord[] = [];

    const merge = () => {
      const map = new Map<string, AppUserRecord>();
      for (const u of webDocs) {
        map.set((u.email || u.id).trim().toLowerCase(), u);
      }
      for (const c of checkinDocs) {
        const key = (c.email || c.id).trim().toLowerCase();
        const prev = map.get(key);
        if (!prev) {
          map.set(key, c);
        } else {
          const isBanned = prev.status === 'banned' || c.status === 'banned';
          const pick = (c.lastSeenAt?.toMillis() ?? 0) >= (prev.lastSeenAt?.toMillis() ?? 0) ? c : prev;
          map.set(key, {
            ...prev,
            ...pick,
            status: isBanned ? 'banned' : 'active',
            sourceCol: 'app_checkins',
            emailHash: c.id,
            userDocId: prev.id,
          });
        }
      }
      const list = Array.from(map.values()).sort(
        (a, b) => (b.lastSeenAt?.toMillis() ?? 0) - (a.lastSeenAt?.toMillis() ?? 0)
      );
      setRecords(list);
      setLoading(false);
    };

    const unsubUsers = onSnapshot(
      collection(db, 'users'),
      (snap) => {
        webDocs = snap.docs.map((d) => {
          const data = d.data();
          return {
            id: d.id,
            ownerUid: String(data.ownerUid || d.id),
            email: String(data.email || ''),
            displayName: String(data.displayName || ''),
            deviceModel: String(data.deviceModel || ''),
            platform: (data.platform || 'android') as 'android' | 'windows' | 'web',
            status: (data.status || 'active') as 'active' | 'banned',
            createdAt: (data.createdAt as Timestamp) || null,
            lastSeenAt: (data.lastSeenAt as Timestamp) || null,
            sourceCol: 'users',
          };
        });
        merge();
      },
      (err) => {
        setLoading(false);
        handleFirestoreError(err, OperationType.LIST, 'users');
      }
    );

    const unsubCheckins = onSnapshot(
      collection(db, 'app_checkins'),
      (snap) => {
        checkinDocs = snap.docs.map((d) => {
          const data = d.data();
          return {
            id: d.id,
            ownerUid: d.id,
            email: String(data.email || ''),
            displayName: String(data.displayName || ''),
            deviceModel: String(data.deviceModel || ''),
            platform: (data.platform || 'android') as 'android' | 'windows' | 'web',
            appVersion: String(data.appVersion || ''),
            status: (data.status || 'active') as 'active' | 'banned',
            createdAt: (data.createdAt as Timestamp) || null,
            lastSeenAt: (data.lastSeenAt as Timestamp) || null,
            sourceCol: 'app_checkins',
            emailHash: d.id,
          };
        });
        merge();
      },
      (err) => {
        setLoading(false);
        handleFirestoreError(err, OperationType.LIST, 'app_checkins');
      }
    );

    return () => {
      unsubUsers();
      unsubCheckins();
    };
  }, [authReady, isOwner]);

  const handleToggleBan = async (rec: AppUserRecord) => {
    const nextStatus = rec.status === 'banned' ? 'active' : 'banned';
    const isBanned = nextStatus === 'banned';
    try {
      const hash = rec.emailHash || (rec.email ? await sha256Hex(rec.email) : '');
      if (hash) {
        await setDoc(doc(db, 'app_bans', hash), {
          banned: isBanned,
          updatedAt: serverTimestamp(),
        });
      }
      if (rec.sourceCol === 'app_checkins' && rec.id) {
        await updateDoc(doc(db, 'app_checkins', rec.id), {
          status: nextStatus,
          lastSeenAt: serverTimestamp(),
        });
      }
      if (rec.userDocId) {
        await updateDoc(doc(db, 'users', rec.userDocId), {
          status: nextStatus,
          lastSeenAt: serverTimestamp(),
        });
      } else if (rec.sourceCol !== 'app_checkins' && rec.id) {
        await updateDoc(doc(db, 'users', rec.id), {
          status: nextStatus,
          lastSeenAt: serverTimestamp(),
        });
      }
    } catch (err) {
      handleFirestoreError(err, OperationType.UPDATE, `users/${rec.id}`);
    }
  };

  const handleDelete = async (rec: AppUserRecord) => {
    try {
      if (rec.sourceCol === 'app_checkins' && rec.id) {
        await deleteDoc(doc(db, 'app_checkins', rec.id));
      }
      if (rec.userDocId) {
        await deleteDoc(doc(db, 'users', rec.userDocId));
      } else if (rec.sourceCol !== 'app_checkins' && rec.id) {
        await deleteDoc(doc(db, 'users', rec.id));
      }
      const hash = rec.emailHash || (rec.email ? await sha256Hex(rec.email) : '');
      if (hash && rec.status !== 'banned') {
        await deleteDoc(doc(db, 'app_bans', hash)).catch(() => {});
      }
    } catch (err) {
      handleFirestoreError(err, OperationType.DELETE, `users/${rec.id}`);
    }
  };

  const handleAdminSignIn = async () => {
    setErrorMsg('');
    try {
      await signInWithPopup(auth, googleProvider);
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : 'লগইন করা যায়নি।');
    }
  };

  // Reference unused imports cleanly if needed
  void orderBy;
  void limit;

  return (
    <div className="min-h-screen bg-slate-950 text-slate-100 p-6">
      <div className="mx-auto max-w-5xl space-y-6">
        <div className="flex flex-wrap items-center justify-between gap-4 border-b border-slate-800 pb-4">
          <div className="flex items-center gap-3">
            <ShieldCheck className="h-7 w-7 text-sky-400" />
            <div>
              <h1 className="text-xl font-bold text-white">অ্যাডমিন প্যানেল (গোপন)</h1>
              <p className="text-xs text-slate-400">
                কে কে PC Connector ব্যবহার করছে তার নাম, Gmail এবং অ্যাক্সেস কন্ট্রোল
              </p>
            </div>
          </div>
          <div className="flex items-center gap-2">
            {user && (
              <button
                type="button"
                onClick={() => signOut(auth)}
                className="inline-flex items-center gap-1.5 rounded-lg border border-slate-700 px-3 py-1.5 text-xs hover:bg-slate-800"
              >
                <LogOut className="h-3.5 w-3.5" />
                লগআউট
              </button>
            )}
            <button
              type="button"
              onClick={onBack}
              className="inline-flex items-center gap-1.5 rounded-lg bg-slate-800 px-3 py-1.5 text-xs hover:bg-slate-700"
            >
              <ArrowLeft className="h-3.5 w-3.5" />
              মূল পেজ
            </button>
          </div>
        </div>

        {!authReady ? (
          <p className="text-sm text-slate-400">যাচাই হচ্ছে…</p>
        ) : !user ? (
          <div className="mx-auto max-w-sm rounded-2xl border border-slate-800 bg-slate-900 p-6 text-center space-y-4">
            <p className="text-sm text-slate-300">
              শুধুমাত্র অ্যাডমিন ({ADMIN_EMAIL}) এই প্যানেলে প্রবেশ করতে পারবেন।
            </p>
            <button
              type="button"
              onClick={handleAdminSignIn}
              className="w-full rounded-xl bg-sky-600 px-4 py-2.5 text-sm font-semibold text-white hover:bg-sky-500"
            >
              অ্যাডমিন Google লগইন
            </button>
            {errorMsg && <p className="text-xs text-rose-400">{errorMsg}</p>}
          </div>
        ) : !isOwner ? (
          <div className="rounded-xl border border-rose-500/40 bg-rose-950/30 p-6 text-center space-y-2">
            <p className="font-bold text-rose-300">প্রবেশাধিকার নেই</p>
            <p className="text-xs text-rose-200">
              আপনি {user.email} দিয়ে লগইন করেছেন। শুধু {ADMIN_EMAIL} এই প্যানেল দেখতে পারবেন।
            </p>
          </div>
        ) : (
          <div className="space-y-4">
            <div className="grid grid-cols-1 sm:grid-cols-3 gap-4">
              <div className="rounded-xl border border-slate-800 bg-slate-900 p-4">
                <p className="text-xs text-slate-400">মোট ব্যবহারকারী</p>
                <p className="mt-1 text-2xl font-bold text-white flex items-center gap-2">
                  <Users className="h-5 w-5 text-sky-400" />
                  {records.length}
                </p>
              </div>
              <div className="rounded-xl border border-slate-800 bg-slate-900 p-4">
                <p className="text-xs text-slate-400">সক্রিয়</p>
                <p className="mt-1 text-2xl font-bold text-emerald-400">
                  {records.filter((r) => r.status === 'active').length}
                </p>
              </div>
              <div className="rounded-xl border border-slate-800 bg-slate-900 p-4">
                <p className="text-xs text-slate-400">বাদ / ব্যান করা</p>
                <p className="mt-1 text-2xl font-bold text-rose-400">
                  {records.filter((r) => r.status === 'banned').length}
                </p>
              </div>
            </div>

            <div className="overflow-x-auto rounded-xl border border-slate-800 bg-slate-900">
              <table className="w-full text-left text-xs">
                <thead className="border-b border-slate-800 bg-slate-950 text-slate-400">
                  <tr>
                    <th className="px-4 py-3">নাম</th>
                    <th className="px-4 py-3">Gmail</th>
                    <th className="px-4 py-3">ডিভাইস</th>
                    <th className="px-4 py-3">অবস্থা</th>
                    <th className="px-4 py-3 text-right">অ্যাকশন</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-800">
                  {loading ? (
                    <tr>
                      <td colSpan={5} className="px-4 py-8 text-center text-slate-400">
                        লোড হচ্ছে…
                      </td>
                    </tr>
                  ) : records.length === 0 ? (
                    <tr>
                      <td colSpan={5} className="px-4 py-8 text-center text-slate-400">
                        এখনো কোনো ব্যবহারকারী লগইন করেননি।
                      </td>
                    </tr>
                  ) : (
                    records.map((rec) => (
                      <tr key={rec.id} className="hover:bg-slate-800/40">
                        <td className="px-4 py-3 font-semibold text-white">{rec.displayName}</td>
                        <td className="px-4 py-3 font-mono text-sky-300">{rec.email}</td>
                        <td className="px-4 py-3 text-slate-300">
                          {rec.deviceModel} ({rec.platform})
                        </td>
                        <td className="px-4 py-3">
                          {rec.status === 'active' ? (
                            <span className="font-semibold text-emerald-400">সক্রিয়</span>
                          ) : (
                            <span className="font-semibold text-rose-400">ব্যান করা</span>
                          )}
                        </td>
                        <td className="px-4 py-3 text-right space-x-2 whitespace-nowrap">
                          <button
                            type="button"
                            onClick={() => handleToggleBan(rec)}
                            className={`inline-flex items-center gap-1 rounded-md px-2.5 py-1 text-[11px] font-semibold ${
                              rec.status === 'active'
                                ? 'bg-amber-600/20 text-amber-300 hover:bg-amber-600/35'
                                : 'bg-emerald-600/20 text-emerald-300 hover:bg-emerald-600/35'
                            }`}
                          >
                            <Ban className="h-3 w-3" />
                            {rec.status === 'active' ? 'বাদ দিন (Ban)' : 'চালু করুন'}
                          </button>
                          <button
                            type="button"
                            onClick={() => handleDelete(rec)}
                            className="inline-flex items-center gap-1 rounded-md bg-rose-600/20 px-2.5 py-1 text-[11px] font-semibold text-rose-300 hover:bg-rose-600/35"
                          >
                            <Trash2 className="h-3 w-3" />
                            মুছুন
                          </button>
                        </td>
                      </tr>
                    ))
                  )}
                </tbody>
              </table>
            </div>
          </div>
        )}
      </div>
    </div>
  );
}
