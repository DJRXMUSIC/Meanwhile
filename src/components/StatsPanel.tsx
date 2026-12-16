"use client";

import { useMemo } from "react";
import { useLiveQuery } from "dexie-react-hooks";
import { db } from "@/lib/db";
import type { BgReading, InsulinDose } from "@/lib/types";
import { captureStats, dedupeReadings, fillGaps, withEstimates, type Capture, type Estimate } from "@/lib/gapFill";
import { bucket } from "@/lib/useNow";
import {
  tirWindow,
  medianBgWindow,
  cvWindow,
  avgDailyBolus,
  totalBolusToday,
} from "@/lib/refine";

const DAY = 24 * 3600_000;

export function StatsPanel({
  bgList,
  estimates,
  insulinList,
  now,
  tirLow,
  tirHigh,
}: {
  bgList: BgReading[];
  estimates: Estimate[];
  insulinList: InsulinDose[];
  now: number;
  tirLow: number;
  tirHigh: number;
}) {
  // missed readings count as their estimates, so a gap doesn't skew the numbers
  const all = useMemo(() => withEstimates(dedupeReadings(bgList), estimates), [bgList, estimates]);

  // The home screen holds four days of readings; TIR · 9d reads its own nine.
  // Bucketed to 5 minutes so the subscription isn't rebuilt on every tick.
  const since9 = bucket(now, 5 * 60_000) - 9 * DAY;
  const bg9 = useLiveQuery(() => db().bg.where("ts").above(since9).sortBy("ts"), [since9]);
  const all9 = useMemo(() => {
    if (!bg9) return null;
    const once = dedupeReadings(bg9);
    return withEstimates(once, fillGaps(once));
  }, [bg9]);

  const tir24 = tirWindow(all, 1 * DAY, tirLow, tirHigh);
  const tir72 = tirWindow(all, 3 * DAY, tirLow, tirHigh);
  const tir9d = all9 ? tirWindow(all9, 9 * DAY, tirLow, tirHigh) : null;
  const median3d = medianBgWindow(all, 3 * DAY);
  const cv3d = cvWindow(all, 3 * DAY);
  const cap24 = captureStats(bgList, estimates, 1 * DAY, now);
  const est = (list: BgReading[], w: number) => list.filter((r) => r.estimated && r.ts >= Date.now() - w).length;
  const pts = (list: BgReading[], n: number, w: number) => {
    const e = est(list, w);
    return `${n} pts${e ? ` · ${e} est.` : ""}`;
  };
  const dailyBolus3d = avgDailyBolus(insulinList, 3);
  const today = totalBolusToday(insulinList);

  return (
    <section className="mx-3 rounded-2xl bg-surface p-3 ring-1 ring-white/5">
      <div className="flex items-center justify-between mb-2 px-1">
        <div className="text-xs uppercase tracking-wider text-muted">Statistics</div>
        <div className="num text-[10px] text-muted rounded-md bg-surface2 px-1.5 py-0.5 ring-1 ring-white/5">
          {tirLow}–{tirHigh}
        </div>
      </div>
      <div className="grid grid-cols-2 gap-2">
        <Tile
          label="TIR · 24h"
          value={tir24.n ? `${(tir24.tir * 100).toFixed(0)}%` : "—"}
          hint={tir24.n ? pts(all, tir24.n, DAY) : "no data"}
        />
        <Tile
          label="TIR · 3d"
          value={tir72.n ? `${(tir72.tir * 100).toFixed(0)}%` : "—"}
          hint={tir72.n ? pts(all, tir72.n, 3 * DAY) : "no data"}
        />
        <Tile
          label="TIR · 9d"
          value={tir9d?.n ? `${(tir9d.tir * 100).toFixed(0)}%` : "—"}
          hint={!all9 ? "…" : tir9d?.n ? pts(all9, tir9d.n, 9 * DAY) : "no data"}
        />
        <Tile
          label="Median BG · 3d"
          value={median3d != null ? `${Math.round(median3d)}` : "—"}
          hint="mg/dL"
        />
        <Tile
          label="CV · 3d"
          value={cv3d ? `${(cv3d.cv * 100).toFixed(0)}%` : "—"}
          hint={cv3d ? `SD ${Math.round(cv3d.sd)} mg/dL` : "no data"}
        />
        <Tile label="Caught · 24h" value={caughtPct(cap24)} hint={caughtHint(cap24)} />
        <Tile
          label="Avg daily bolus · 3d"
          value={dailyBolus3d != null ? `${dailyBolus3d.units.toFixed(1)}` : "—"}
          hint={dailyBolus3d != null ? `U / day · ${dailyBolus3d.n} dose${dailyBolus3d.n === 1 ? "" : "s"}` : "no data"}
        />
        <Tile
          label="Total bolus · today"
          value={`${today.units.toFixed(1)}`}
          hint={`${today.n} dose${today.n === 1 ? "" : "s"}`}
        />
      </div>
    </section>
  );
}

// Readings caught: the share of 5-minute readings that arrived; the rest were estimated or missing.
function caughtPct(c: Capture): string {
  return c.expected ? `${Math.round((c.caught / c.expected) * 100)}%` : "—";
}

function caughtHint(c: Capture): string {
  if (!c.expected) return "no data";
  if (!c.estimated && !c.missing) return "all caught";
  return [c.estimated ? `${c.estimated} est.` : "", c.missing ? `${c.missing} missing` : ""].filter(Boolean).join(" · ");
}

function Tile({
  label,
  value,
  hint,
  wide,
}: {
  label: string;
  value: string;
  hint?: string;
  wide?: boolean;
}) {
  return (
    <div className={`rounded-xl bg-surface2/60 p-3 ring-1 ring-white/5 ${wide ? "col-span-2" : ""}`}>
      <div className="text-[10px] uppercase tracking-wider text-muted">{label}</div>
      <div className="num text-2xl font-semibold mt-0.5 text-ink">{value}</div>
      {hint && <div className="text-[11px] text-muted">{hint}</div>}
    </div>
  );
}
