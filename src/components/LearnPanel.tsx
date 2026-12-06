"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import { deleteInsulin, logInsulin } from "@/lib/db";
import type { InsulinDose } from "@/lib/types";
import { EditDoseSheet } from "./EditDoseSheet";

const QUICK_UNITS = [1, 2, 3, 4, 5, 6, 7, 8, 9];

// How long a plain message stays on screen.
const TOAST_MS = 6000;
// How long a just-logged dose can be undone or edited from its message. It is kept
// (in localStorage) across leaving the app and coming back, for this long after logging.
const UNDO_MS = 30_000;
const UNDO_KEY = "meanwhile.undo";
// Two taps of the same value inside this window are almost certainly one
// intended dose registered twice.
const DUPLICATE_MS = 2000;

type ToastAction = { label: string; run: () => Promise<void> };
type Toast = { id: number; text: string; tone: "good" | "warn"; actions: ToastAction[]; until: number };
// A just-logged dose's message, as saved so it survives the app being left and reopened.
type SavedUndo = { text: string; tone: "good" | "warn"; dose: InsulinDose; undoLabel: string; until: number };

function readSavedUndo(): SavedUndo | null {
  try {
    const raw = localStorage.getItem(UNDO_KEY);
    if (!raw) return null;
    const u = JSON.parse(raw) as SavedUndo;
    return u && u.until > Date.now() && u.dose?.id != null ? u : null;
  } catch {
    return null;
  }
}

function saveUndo(u: SavedUndo | null) {
  try {
    if (u) localStorage.setItem(UNDO_KEY, JSON.stringify(u));
    else localStorage.removeItem(UNDO_KEY);
  } catch {
    // private mode or storage blocked: the message still shows while the app stays open
  }
}

export function LearnPanel() {
  const [busy, setBusy] = useState<string | null>(null);
  const [toast, setToast] = useState<Toast | null>(null);
  const [openDose, setOpenDose] = useState(false);
  const [editing, setEditing] = useState<InsulinDose | null>(null);

  // Keyed by toast id rather than by message text: two identical messages
  // used to cancel each other's timers, so the second toast could vanish
  // early or the first could clear the second.
  const timerRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const toastSeq = useRef(0);
  const lastQuickRef = useRef<{ units: number; at: number } | null>(null);

  const show = useCallback(
    (text: string, actions: ToastAction[] = [], tone: "good" | "warn" = "good", until = Date.now() + TOAST_MS) => {
      const id = ++toastSeq.current;
      setToast({ id, text, tone, actions, until });
      if (timerRef.current) clearTimeout(timerRef.current);
      timerRef.current = setTimeout(() => {
        setToast((t) => (t && t.id === id ? null : t));
      }, Math.max(0, until - Date.now()));
    },
    []
  );

  // A just-logged dose: its message with Edit and Undo, for UNDO_MS, kept across leaving
  // the app. Either button (or the time running out) ends it.
  const showLogged = useCallback(
    (u: SavedUndo) => {
      saveUndo(u);
      show(
        u.text,
        [
          {
            label: "Edit",
            run: async () => {
              saveUndo(null);
              setToast(null);
              setEditing(u.dose);
            },
          },
          {
            label: u.undoLabel,
            run: async () => {
              saveUndo(null);
              if (u.dose.id != null) await deleteInsulin(u.dose.id);
              lastQuickRef.current = null;
              show(`Removed ${u.dose.units}U`);
            },
          },
        ],
        u.tone,
        u.until
      );
    },
    [show]
  );

  useEffect(() => {
    // back in the app (or the page reloaded): the last dose's Undo, if its 30 s aren't up
    const restore = () => {
      if (document.visibilityState === "hidden") return;
      const u = readSavedUndo();
      if (u) {
        showLogged(u);
      } else {
        setToast((t) => (t && t.until <= Date.now() ? null : t));
      }
    };
    restore();
    document.addEventListener("visibilitychange", restore);
    return () => {
      document.removeEventListener("visibilitychange", restore);
      if (timerRef.current) clearTimeout(timerRef.current);
    };
  }, [showLogged]);

  const quickLog = async (units: number) => {
    const key = `u${units}`;
    setBusy(key);
    try {
      const now = Date.now();
      const row: Omit<InsulinDose, "id"> = {
        ts: now,
        units,
        kind: "bolus",
        source: "quick",
        entered_at: now,
        backdated_min: 0,
        note: `quick ${units}U`,
      };
      const id = await logInsulin(row);

      const prev = lastQuickRef.current;
      const duplicate = !!prev && prev.units === units && now - prev.at < DUPLICATE_MS;
      lastQuickRef.current = { units, at: now };

      showLogged({
        text: duplicate ? `Logged ${units}U twice` : `Logged ${units}U`,
        tone: duplicate ? "warn" : "good",
        dose: { ...row, id },
        undoLabel: duplicate ? "Undo one" : "Undo",
        until: now + UNDO_MS,
      });
    } finally {
      setBusy(null);
    }
  };

  return (
    <div className="px-3 space-y-2">
      <div className="rounded-2xl bg-surface ring-1 ring-white/10 p-3">
        <div className="flex items-center justify-between mb-2">
          <div className="text-xs uppercase tracking-wider text-muted">Quick bolus</div>
          <button
            onClick={() => setOpenDose(true)}
            className="text-xs rounded-full bg-accent/15 ring-1 ring-accent/40 text-accent px-3 py-1"
          >
            Custom dose…
          </button>
        </div>
        <div className="grid grid-cols-3 gap-1.5">
          {QUICK_UNITS.map((u) => (
            <button
              key={u}
              disabled={busy === `u${u}`}
              onClick={() => quickLog(u)}
              aria-label={`Log ${u} units`}
              className={`num h-9 rounded-lg bg-surface2 active:scale-[0.97] transition text-sm font-semibold ${
                busy === `u${u}` ? "opacity-50" : "hover:bg-surface2/80"
              }`}
            >
              {u}<span className="text-[10px] text-muted ml-0.5">U</span>
            </button>
          ))}
        </div>
      </div>

      {toast && (
        <div
          role="status"
          aria-live="polite"
          className={`flex items-center gap-2 rounded-xl px-3 py-2 ring-1 ${
            toast.tone === "warn"
              ? "bg-warn/15 ring-warn/40 text-warn"
              : "bg-good/10 ring-good/30 text-good"
          }`}
        >
          <span className="flex-1 min-w-0 text-xs truncate">{toast.text}</span>
          {toast.actions.map((a) => (
            <button
              key={a.label}
              onClick={async () => {
                if (timerRef.current) clearTimeout(timerRef.current);
                await a.run();
              }}
              className="shrink-0 rounded-full bg-white/10 ring-1 ring-white/15 text-ink px-2.5 py-1 text-xs font-medium"
            >
              {a.label}
            </button>
          ))}
        </div>
      )}

      {openDose && (
        <CustomDoseSheet
          onClose={() => setOpenDose(false)}
          onLogged={(msg, dose) =>
            showLogged({ text: msg, tone: "good", dose, undoLabel: "Undo", until: Date.now() + UNDO_MS })
          }
        />
      )}
      {editing && (
        <EditDoseSheet dose={editing} onClose={() => setEditing(null)} />
      )}
    </div>
  );
}

// ---- Shared sheet chrome ------------------------------------------------

function Sheet({ children, onClose }: { children: React.ReactNode; onClose: () => void }) {
  // Closes only for a press that starts and ends on the dark backdrop. When the keyboard
  // closes mid-tap the sheet slides down, and the end of a tap on one of its buttons
  // could otherwise land on the backdrop and close it.
  const downOnBackdrop = useRef(false);
  return (
    <div
      className="fixed inset-0 z-30 bg-black/60 backdrop-blur-sm grid items-end"
      onPointerDown={(e) => { downOnBackdrop.current = e.target === e.currentTarget; }}
      onClick={(e) => {
        if (downOnBackdrop.current && e.target === e.currentTarget) onClose();
        downOnBackdrop.current = false;
      }}
    >
      <div
        className="rounded-t-3xl bg-surface ring-1 ring-white/10 mx-auto w-full max-w-xl max-h-[88svh] overflow-y-auto overflow-x-hidden"
        style={{
          paddingLeft: "max(env(safe-area-inset-left), 16px)",
          paddingRight: "max(env(safe-area-inset-right), 16px)",
          paddingTop: 16,
          paddingBottom: "calc(env(safe-area-inset-bottom) + 16px)",
        }}
        onClick={(e) => e.stopPropagation()}
      >
        <div className="mx-auto h-1 w-12 rounded-full bg-white/15 mb-4" />
        {children}
      </div>
    </div>
  );
}

// Time model shared by both sheets: either a preset offset in minutes
// (0/10/20/30) or an absolute clock time. Defaults to "Now".
function useWhen() {
  const [offsetMin, setOffsetMin] = useState<number | null>(0); // null = "Custom time"
  const [customTimeStr, setCustomTimeStr] = useState(() => toHHMM(new Date()));

  const ts =
    offsetMin != null ? Date.now() - offsetMin * 60_000 : hhmmToTsToday(customTimeStr);
  const effectiveOffset = Math.max(0, Math.round((Date.now() - ts) / 60_000));

  return { offsetMin, setOffsetMin, customTimeStr, setCustomTimeStr, ts, effectiveOffset };
}

function WhenPicker({ when }: { when: ReturnType<typeof useWhen> }) {
  const { offsetMin, setOffsetMin, customTimeStr, setCustomTimeStr, ts, effectiveOffset } = when;
  return (
    <div className="mt-4">
      <div className="flex items-baseline justify-between mb-1">
        <div className="text-xs uppercase tracking-wider text-muted">When</div>
        <div className="text-sm text-muted">
          {new Date(ts).toLocaleTimeString([], { hour: "2-digit", minute: "2-digit" })}
          {effectiveOffset > 0 && ` · ${effectiveOffset}m ago`}
        </div>
      </div>

      <div className="grid grid-cols-4 gap-1.5">
        <TimeBtn label="Now"  active={offsetMin === 0}  onClick={() => setOffsetMin(0)} />
        <TimeBtn label="−10m" active={offsetMin === 10} onClick={() => setOffsetMin(10)} />
        <TimeBtn label="−20m" active={offsetMin === 20} onClick={() => setOffsetMin(20)} />
        <TimeBtn label="−30m" active={offsetMin === 30} onClick={() => setOffsetMin(30)} />
      </div>

      <button
        onMouseDown={keepFocus}
        onPointerDown={keepFocus}
        onClick={() => setOffsetMin(offsetMin == null ? 0 : null)}
        className={`mt-2 w-full rounded-xl px-3 py-2 text-sm font-medium transition ${
          offsetMin == null
            ? "bg-accent/15 ring-1 ring-accent/50 text-ink"
            : "bg-surface2/60 ring-1 ring-white/5 text-muted"
        }`}
      >
        {offsetMin == null ? "Pick another time ▾" : "Custom time…"}
      </button>

      {offsetMin == null && (
        <div className="mt-2">
          <input
            type="time"
            value={customTimeStr}
            onChange={(e) => setCustomTimeStr(e.target.value)}
            className="num block w-full max-w-full h-12 text-center rounded-xl bg-surface2 text-base outline-none ring-1 ring-white/5 focus:ring-accent/60 box-border"
          />
        </div>
      )}
    </div>
  );
}

// ---- Custom bolus -------------------------------------------------------

function CustomDoseSheet({
  onClose,
  onLogged,
}: {
  onClose: () => void;
  onLogged: (msg: string, dose: InsulinDose) => void;
}) {
  const [unitsText, setUnitsText] = useState("");
  const [submitting, setSubmitting] = useState(false);
  const inputRef = useRef<HTMLInputElement>(null);
  const when = useWhen();

  // Auto-focus the units input on open and pre-select so the user can
  // immediately type the dose with the native numeric keyboard.
  useEffect(() => {
    const id = window.setTimeout(() => {
      inputRef.current?.focus();
      inputRef.current?.select();
    }, 50);
    return () => window.clearTimeout(id);
  }, []);

  const units = parseFloat(unitsText);
  // Doses are whole units — a fraction is refused rather than rounded, so
  // the number logged is always the number that was typed.
  const validUnits = Number.isInteger(units) && units > 0;
  const fractional = Number.isFinite(units) && !Number.isInteger(units);

  const submit = async () => {
    if (!validUnits) return;
    setSubmitting(true);
    try {
      const { ts, effectiveOffset } = when;
      const enteredAt = Date.now();
      const row: Omit<InsulinDose, "id"> = {
        ts,
        units,
        kind: "bolus",
        source: "custom",
        entered_at: enteredAt,
        backdated_min: effectiveOffset,
        note: effectiveOffset > 0 ? `backdated ${effectiveOffset}m` : undefined,
      };
      const id = await logInsulin(row);
      onLogged(
        `Logged ${units}U · ${effectiveOffset === 0 ? "now" : `${effectiveOffset}m ago`}`,
        { ...row, id }
      );
      onClose();
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <Sheet onClose={onClose}>
      <h2 className="text-lg font-semibold">Custom bolus</h2>

      <div className="mt-3">
        <div className="text-xs uppercase tracking-wider text-muted mb-1">Units</div>
        <input
          ref={inputRef}
          type="number"
          inputMode="numeric"
          step="1"
          min="0"
          placeholder="0"
          value={unitsText}
          onChange={(e) => setUnitsText(e.target.value)}
          onKeyDown={(e) => { if (e.key === "Enter") submit(); }}
          className="num w-full h-14 text-center rounded-xl bg-surface2 text-3xl font-semibold outline-none ring-1 ring-white/5 focus:ring-accent/60"
        />
        {fractional && (
          <p className="text-[11px] text-warn mt-1.5">Whole units only.</p>
        )}
      </div>

      <WhenPicker when={when} />

      <div className="mt-5 flex gap-2">
        <button onClick={onClose} className="flex-1 rounded-xl bg-surface2 px-3 py-3 text-sm">Cancel</button>
        <button
          onClick={submit}
          disabled={submitting || !validUnits}
          className="flex-1 rounded-xl bg-accent text-white px-3 py-3 text-sm font-medium disabled:opacity-40"
        >
          {submitting ? "Logging…" : `Log ${validUnits ? units : "—"}U`}
        </button>
      </div>
    </Sheet>
  );
}

// ---- Bits ---------------------------------------------------------------

// A press on a time choice leaves the focus (and the keyboard) where it is: taking it away
// closed the keyboard and jolted the sheet while the dose was being typed.
function keepFocus(e: React.MouseEvent | React.PointerEvent) {
  e.preventDefault();
}

function TimeBtn({ label, active, onClick }: { label: string; active: boolean; onClick: () => void }) {
  return (
    <button
      type="button"
      onMouseDown={keepFocus}
      onPointerDown={keepFocus}
      onClick={onClick}
      className={`h-11 rounded-xl text-sm font-semibold transition ${
        active
          ? "bg-accent text-white"
          : "bg-surface2/60 ring-1 ring-white/5 text-ink hover:bg-surface2"
      }`}
    >
      {label}
    </button>
  );
}

function toHHMM(d: Date): string {
  const pad = (n: number) => n.toString().padStart(2, "0");
  return `${pad(d.getHours())}:${pad(d.getMinutes())}`;
}

function hhmmToTsToday(hhmm: string): number {
  const [h, m] = hhmm.split(":").map(Number);
  const d = new Date();
  d.setHours(h || 0, m || 0, 0, 0);
  let ts = d.getTime();
  // If the picked time is in the future, assume the user meant yesterday.
  if (ts > Date.now()) ts -= 24 * 3600_000;
  return ts;
}
