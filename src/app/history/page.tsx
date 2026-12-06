"use client";

import { useEffect, useState } from "react";
import { everBridge } from "@/lib/native";

// Automated change history: what the app changed by itself, newest first, the last 8 days.

type Entry = { t: number; text: string };

function read(): Entry[] | null {
  const app = everBridge();
  if (!app?.history) return null;
  try {
    const list = JSON.parse(app.history()) as Entry[];
    return Array.isArray(list) ? list.slice().reverse() : [];
  } catch {
    return [];
  }
}

function when(t: number): string {
  const d = new Date(t);
  const day = d.toLocaleDateString(undefined, { weekday: "short", day: "numeric", month: "short" });
  const time = d.toLocaleTimeString(undefined, { hour: "numeric", minute: "2-digit" });
  return `${day} · ${time}`;
}

export default function HistoryPage() {
  const [entries, setEntries] = useState<Entry[] | null>(null);
  const [ready, setReady] = useState(false);

  useEffect(() => {
    const load = () => setEntries(read());
    load();
    setReady(true);
    const t = setInterval(load, 10_000);
    return () => clearInterval(t);
  }, []);

  if (!ready) return null;
  if (entries === null) return <div className="p-6 text-muted">History is in the Meanwhile v6 app.</div>;

  return (
    <main className="px-3 pb-10 space-y-3">
      <h1 className="px-1 pt-1 text-base font-semibold">Automated change history</h1>
      {entries.length === 0 ? (
        <p className="px-1 text-sm text-muted">No changes.</p>
      ) : (
        <ul className="rounded-2xl bg-surface ring-1 ring-white/5 divide-y divide-white/5">
          {entries.map((e, i) => (
            <li key={`${e.t}-${i}`} className="px-4 py-3">
              <div className="text-[12px] text-muted num">{when(e.t)}</div>
              <div className="text-sm mt-0.5">{e.text}</div>
            </li>
          ))}
        </ul>
      )}
    </main>
  );
}
