"use client";

import React, { useCallback, useEffect, useRef, useState } from "react";
import { ChevronLeft, ChevronRight, Loader2, RefreshCw, Search } from "lucide-react";
import type { Result } from "@/lib/adminTypes";

/** Load data through a server action; re-runs when `key` changes. */
export function useAdminQuery<T>(load: () => Promise<Result<T>>, key: string) {
  const [state, setState] = useState<{ key: string | null; data: T | null; error: string | null }>({
    key: null,
    data: null,
    error: null,
  });
  const [refreshing, setRefreshing] = useState(false);
  const loadRef = useRef(load);
  // Declared before the fetching effect, so it always runs first.
  useEffect(() => {
    loadRef.current = load;
  });

  useEffect(() => {
    let cancelled = false;
    loadRef.current().then((res) => {
      if (cancelled) return;
      setState((prev) =>
        res.error !== undefined ? { key, data: prev.data, error: res.error } : { key, data: res.data, error: null },
      );
    });
    return () => {
      cancelled = true;
    };
  }, [key]);

  const refresh = useCallback(async () => {
    setRefreshing(true);
    const res = await loadRef.current();
    setState((prev) =>
      res.error !== undefined ? { ...prev, error: res.error } : { ...prev, data: res.data, error: null },
    );
    setRefreshing(false);
  }, []);

  // Previous data stays visible while a new key loads, so tables don't flash.
  return { data: state.data, error: state.error, loading: refreshing || state.key !== key, refresh };
}

export function PageHeader({
  title,
  subtitle,
  actions,
}: {
  title: string;
  subtitle?: string;
  actions?: React.ReactNode;
}) {
  return (
    <div className="flex flex-col gap-4 sm:flex-row sm:items-end sm:justify-between mb-8">
      <div>
        <h1 className="text-xl sm:text-2xl font-bold uppercase tracking-wider text-tui-text">{title}</h1>
        {subtitle && <p className="mt-1 text-tui-text-muted uppercase text-[11px]">[ {subtitle} ]</p>}
      </div>
      {actions && <div className="flex flex-wrap gap-2">{actions}</div>}
    </div>
  );
}

export function Panel({
  title,
  children,
  className = "",
  accent = "amber",
  right,
}: {
  title?: string;
  children: React.ReactNode;
  className?: string;
  accent?: "amber" | "purple" | "green" | "red";
  right?: React.ReactNode;
}) {
  const bar = { amber: "bg-tui-amber", purple: "bg-tui-purple", green: "bg-tui-green", red: "bg-tui-red" }[accent];
  return (
    <section className={`relative border border-tui-border bg-tui-panel ${className}`}>
      <div className={`absolute left-0 right-0 top-0 h-0.5 ${bar}`} />
      {title && (
        <header className="flex items-center justify-between gap-2 border-b border-tui-border px-4 py-3">
          <h2 className="text-[11px] font-bold uppercase tracking-wider text-tui-text">{title}</h2>
          {right}
        </header>
      )}
      <div className="p-4">{children}</div>
    </section>
  );
}

export function StatTile({
  label,
  value,
  hint,
  tone = "default",
}: {
  label: string;
  value: React.ReactNode;
  hint?: React.ReactNode;
  tone?: "default" | "amber" | "green" | "red" | "purple";
}) {
  const color = {
    default: "text-tui-text",
    amber: "text-tui-amber",
    green: "text-tui-green",
    red: "text-tui-red",
    purple: "text-tui-purple",
  }[tone];
  return (
    <div className="border border-tui-border bg-tui-panel p-4 min-w-0">
      <div className="text-[10px] uppercase tracking-wider text-tui-text-muted truncate">{label}</div>
      <div className={`mt-2 text-2xl font-bold tabular-nums ${color}`}>{value}</div>
      {hint && <div className="mt-1 text-[10px] uppercase text-tui-text-muted truncate">{hint}</div>}
    </div>
  );
}

type ButtonProps = React.ButtonHTMLAttributes<HTMLButtonElement> & {
  variant?: "default" | "primary" | "danger" | "ghost";
  busy?: boolean;
};

export function Button({ variant = "default", busy, children, className = "", disabled, ...rest }: ButtonProps) {
  const styles = {
    default: "border-tui-border text-tui-text hover:border-tui-amber hover:text-tui-amber",
    primary: "border-tui-amber bg-tui-amber text-tui-bg hover:opacity-90",
    danger: "border-tui-red/60 text-tui-red hover:bg-tui-red hover:text-white",
    ghost: "border-transparent text-tui-text-muted hover:text-tui-text",
  }[variant];
  return (
    <button
      type="button"
      {...rest}
      disabled={disabled || busy}
      className={`inline-flex items-center justify-center gap-1.5 border px-3 py-1.5 text-[11px] font-mono uppercase tracking-wide transition-colors disabled:cursor-not-allowed disabled:opacity-50 cursor-pointer ${styles} ${className}`}
    >
      {busy && <Loader2 className="h-3 w-3 animate-spin" aria-hidden />}
      {children}
    </button>
  );
}

export function Badge({ tone = "default", children }: { tone?: "default" | "amber" | "green" | "red" | "purple"; children: React.ReactNode }) {
  const styles = {
    default: "border-tui-border text-tui-text-muted",
    amber: "border-tui-amber/60 text-tui-amber",
    green: "border-tui-green/60 text-tui-green",
    red: "border-tui-red/60 text-tui-red",
    purple: "border-tui-purple/60 text-tui-purple",
  }[tone];
  return <span className={`inline-block border px-1.5 py-0.5 text-[10px] uppercase tracking-wide whitespace-nowrap ${styles}`}>{children}</span>;
}

export function SearchInput({
  value,
  onChange,
  placeholder,
}: {
  value: string;
  onChange: (v: string) => void;
  placeholder: string;
}) {
  // The input owns its text; the parent only hears about it after a pause.
  const [local, setLocal] = useState(value);
  useEffect(() => {
    if (local === value) return;
    const t = setTimeout(() => onChange(local), 300);
    return () => clearTimeout(t);
  }, [local, value, onChange]);
  return (
    <label className="relative flex-1 min-w-[200px]">
      <span className="sr-only">{placeholder}</span>
      <Search className="pointer-events-none absolute left-2.5 top-1/2 h-3.5 w-3.5 -translate-y-1/2 text-tui-text-muted" aria-hidden />
      <input
        type="search"
        value={local}
        onChange={(e) => setLocal(e.target.value)}
        placeholder={placeholder}
        className="w-full border border-tui-border bg-tui-input py-2 pl-8 pr-3 text-xs text-tui-text placeholder:text-tui-text-muted focus:border-tui-amber focus:outline-none"
      />
    </label>
  );
}

export function Select({
  value,
  onChange,
  label,
  options,
}: {
  value: string;
  onChange: (v: string) => void;
  label: string;
  options: { value: string; label: string }[];
}) {
  return (
    <label className="flex items-center gap-2 text-[11px] uppercase text-tui-text-muted">
      <span className="sr-only sm:not-sr-only">{label}</span>
      <select
        value={value}
        onChange={(e) => onChange(e.target.value)}
        aria-label={label}
        className="border border-tui-border bg-tui-input px-2 py-2 text-xs text-tui-text focus:border-tui-amber focus:outline-none"
      >
        {options.map((o) => (
          <option key={o.value} value={o.value}>
            {o.label}
          </option>
        ))}
      </select>
    </label>
  );
}

export function Pager({
  offset,
  limit,
  total,
  onChange,
}: {
  offset: number;
  limit: number;
  total: number;
  onChange: (offset: number) => void;
}) {
  if (total <= limit) return <div className="mt-4 text-[10px] uppercase text-tui-text-muted">{total} total</div>;
  const page = Math.floor(offset / limit) + 1;
  const pages = Math.max(1, Math.ceil(total / limit));
  return (
    <div className="mt-4 flex items-center justify-between gap-2 text-[11px] uppercase text-tui-text-muted">
      <span>
        {offset + 1}–{Math.min(offset + limit, total)} of {total}
      </span>
      <div className="flex items-center gap-2">
        <Button variant="ghost" disabled={page <= 1} onClick={() => onChange(Math.max(0, offset - limit))} aria-label="Previous page">
          <ChevronLeft className="h-3.5 w-3.5" />
        </Button>
        <span>
          {page} / {pages}
        </span>
        <Button variant="ghost" disabled={page >= pages} onClick={() => onChange(offset + limit)} aria-label="Next page">
          <ChevronRight className="h-3.5 w-3.5" />
        </Button>
      </div>
    </div>
  );
}

export function RefreshButton({ onClick, loading }: { onClick: () => void; loading: boolean }) {
  return (
    <Button onClick={onClick} disabled={loading} aria-label="Refresh">
      <RefreshCw className={`h-3 w-3 ${loading ? "animate-spin" : ""}`} aria-hidden /> Refresh
    </Button>
  );
}

export function ErrorNotice({ message }: { message: string }) {
  return (
    <div role="alert" className="border border-tui-red/60 bg-tui-red/10 px-4 py-3 text-xs text-tui-red">
      {message}
    </div>
  );
}

export function Empty({ children }: { children: React.ReactNode }) {
  return <div className="py-10 text-center text-[11px] uppercase text-tui-text-muted">{children}</div>;
}

export function LoadingRows({ rows = 5 }: { rows?: number }) {
  return (
    <div className="space-y-2" aria-busy="true" aria-label="Loading">
      {Array.from({ length: rows }).map((_, i) => (
        <div key={i} className="h-9 animate-pulse bg-tui-input" />
      ))}
    </div>
  );
}

/** Horizontally scrollable table wrapper so wide tables never widen the page. */
export function TableWrap({ children }: { children: React.ReactNode }) {
  return (
    <div className="-mx-4 overflow-x-auto px-4">
      <table className="w-full min-w-[640px] border-collapse text-left text-xs">{children}</table>
    </div>
  );
}

export const th = "border-b border-tui-border px-2 py-2 text-[10px] font-bold uppercase tracking-wider text-tui-text-muted";
export const td = "border-b border-tui-border-muted px-2 py-2.5 align-middle text-tui-text";

export function formatDate(value: string | null | undefined, withTime = false): string {
  if (!value) return "—";
  const d = new Date(value);
  if (Number.isNaN(d.getTime())) return "—";
  return withTime
    ? d.toLocaleString(undefined, { dateStyle: "medium", timeStyle: "short" })
    : d.toLocaleDateString(undefined, { dateStyle: "medium" });
}

export function relativeTime(value: string | null | undefined): string {
  if (!value) return "never";
  const diff = Date.now() - new Date(value).getTime();
  const mins = Math.round(diff / 60000);
  if (mins < 1) return "just now";
  if (mins < 60) return `${mins}m ago`;
  const hrs = Math.round(mins / 60);
  if (hrs < 24) return `${hrs}h ago`;
  const days = Math.round(hrs / 24);
  if (days < 30) return `${days}d ago`;
  return formatDate(value);
}

/**
 * A confirmation dialog. With `requireText`, the confirm button stays
 * disabled until the admin types that exact text (used for deletes).
 */
export function ConfirmDialog({
  open,
  title,
  body,
  confirmLabel,
  requireText,
  danger,
  busy,
  error,
  onConfirm,
  onCancel,
}: {
  open: boolean;
  title: string;
  body: React.ReactNode;
  confirmLabel: string;
  requireText?: string;
  danger?: boolean;
  busy?: boolean;
  error?: string | null;
  onConfirm: (typed: string) => void;
  onCancel: () => void;
}) {
  const ref = useRef<HTMLDialogElement>(null);
  // Bumped on every open so the body (and its typed text) starts fresh.
  const [generation, setGeneration] = useState(0);
  useEffect(() => {
    const d = ref.current;
    if (!d) return;
    if (open && !d.open) d.showModal();
    else if (!open && d.open) d.close();
  }, [open]);
  return (
    <dialog
      ref={ref}
      onCancel={(e) => {
        e.preventDefault();
        if (!busy) onCancel();
      }}
      onClose={() => setGeneration((g) => g + 1)}
      className="m-auto w-[calc(100%-32px)] max-w-md border border-tui-border bg-tui-panel p-0 text-tui-text backdrop:bg-black/70"
    >
      <DialogBody
        key={generation}
        title={title}
        body={body}
        confirmLabel={confirmLabel}
        requireText={requireText}
        danger={danger}
        busy={busy}
        error={error}
        onConfirm={onConfirm}
        onCancel={onCancel}
      />
    </dialog>
  );
}

function DialogBody({
  title,
  body,
  confirmLabel,
  requireText,
  danger,
  busy,
  error,
  onConfirm,
  onCancel,
}: {
  title: string;
  body: React.ReactNode;
  confirmLabel: string;
  requireText?: string;
  danger?: boolean;
  busy?: boolean;
  error?: string | null;
  onConfirm: (typed: string) => void;
  onCancel: () => void;
}) {
  const [typed, setTyped] = useState("");
  const matches = !requireText || typed.trim().toLowerCase() === requireText.toLowerCase();
  return (
      <form
        method="dialog"
        onSubmit={(e) => {
          e.preventDefault();
          if (matches) onConfirm(typed);
        }}
        className="p-5 font-mono text-xs"
      >
        <h2 className={`mb-3 text-sm font-bold uppercase tracking-wider ${danger ? "text-tui-red" : "text-tui-text"}`}>{title}</h2>
        <div className="mb-4 leading-relaxed text-tui-text-muted">{body}</div>
        {requireText && (
          <label className="mb-4 block">
            <span className="mb-1 block text-[10px] uppercase text-tui-text-muted">
              Type <span className="text-tui-text">{requireText}</span> to confirm
            </span>
            <input
              autoFocus
              value={typed}
              onChange={(e) => setTyped(e.target.value)}
              className="w-full border border-tui-border bg-tui-input px-3 py-2 text-xs text-tui-text focus:border-tui-amber focus:outline-none"
            />
          </label>
        )}
        {error && (
          <p role="alert" className="mb-3 text-tui-red">
            {error}
          </p>
        )}
        <div className="flex justify-end gap-2">
          <Button variant="ghost" onClick={onCancel} disabled={busy}>
            Cancel
          </Button>
          <Button type="submit" variant={danger ? "danger" : "primary"} disabled={!matches} busy={busy}>
            {confirmLabel}
          </Button>
        </div>
      </form>
  );
}
