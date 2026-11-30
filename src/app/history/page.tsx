"use client";

import { useEffect, useState } from "react";
import { everBridge } from "@/lib/native";

// What the app did by itself, newest first: one short line each for the standing routines
// (Sunday morning high alerts off, the 9 pm alarm volume). Nothing here notifies; it's only
// a record to look at.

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
      <section className="rounded-2xl bg-surface p-4 ring-1 ring-white/5">
        <h1 className="text-base font-semibold">Background history</h1>
        <p className="text-[13px] text-muted mt-1">
          What the app did by itself. Sundays 8:30–9:40 am: high alerts off. Every night at 9 pm: alarm volume
          back to High at 80%.
        </p>
      </section>
      {entries.length === 0 ? (
        <p className="px-1 text-sm text-muted">Nothing yet. The first entry appears at 9 pm or on Sunday at 8:30 am.</p>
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
