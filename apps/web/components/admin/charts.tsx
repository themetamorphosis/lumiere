"use client";

import { useState } from "react";
import type { CountRow, DayRow } from "@/lib/adminTypes";

/**
 * Daily counts as a single-series column chart. One hue (the theme accent),
 * so the title names the series and no legend is needed. Hover/focus shows a
 * tooltip; a visually hidden table carries the same data for screen readers.
 */
export function DailyBars({ data, label }: { data: DayRow[]; label: string }) {
  const [hover, setHover] = useState<number | null>(null);
  const W = 600;
  const H = 160;
  const pad = { top: 12, right: 4, bottom: 22, left: 28 };
  const innerW = W - pad.left - pad.right;
  const innerH = H - pad.top - pad.bottom;
  const max = Math.max(1, ...data.map((d) => d.count));
  const nice = max <= 4 ? max : Math.ceil(max / 4) * 4;
  const slot = innerW / Math.max(1, data.length);
  const gap = 2;
  const barW = Math.max(1, slot - gap);
  const y = (v: number) => pad.top + innerH - (v / nice) * innerH;
  const total = data.reduce((s, d) => s + d.count, 0);
  const fmt = (day: string) =>
    new Date(day + "T00:00:00").toLocaleDateString(undefined, { month: "short", day: "numeric" });

  return (
    <figure className="relative">
      <svg
        viewBox={`0 0 ${W} ${H}`}
        className="h-auto w-full"
        role="img"
        aria-label={`${label}: ${total} over the last ${data.length} days`}
        onMouseLeave={() => setHover(null)}
      >
        {/* Integer ticks only: a half-step on a max of 1 would read "1, 1, 0". */}
        {(nice >= 2 && nice % 2 === 0 ? [0, nice / 2, nice] : [0, nice]).map((t) => (
          <g key={t}>
            <line x1={pad.left} x2={W - pad.right} y1={y(t)} y2={y(t)} stroke="var(--border-color)" strokeWidth={1} />
            <text x={pad.left - 6} y={y(t) + 3} textAnchor="end" fontSize={9} fill="var(--text-secondary)">
              {Math.round(t)}
            </text>
          </g>
        ))}
        {data.map((d, i) => {
          const x = pad.left + i * slot + gap / 2;
          const h = Math.max(d.count > 0 ? 2 : 0, innerH - (y(d.count) - pad.top));
          const top = pad.top + innerH - h;
          const r = Math.min(4, barW / 2, h);
          return (
            <g key={d.day}>
              {/* Rounded data-end, square baseline. */}
              {h > 0 && (
                <path
                  d={`M${x},${pad.top + innerH} V${top + r} Q${x},${top} ${x + r},${top} H${x + barW - r} Q${x + barW},${top} ${x + barW},${top + r} V${pad.top + innerH} Z`}
                  fill="var(--accent-amber)"
                  opacity={hover === null || hover === i ? 1 : 0.45}
                />
              )}
              {/* Hit target taller and wider than the mark. */}
              <rect
                x={pad.left + i * slot}
                y={pad.top}
                width={slot}
                height={innerH}
                fill="transparent"
                tabIndex={0}
                aria-label={`${fmt(d.day)}: ${d.count}`}
                onMouseEnter={() => setHover(i)}
                onFocus={() => setHover(i)}
                onBlur={() => setHover(null)}
              />
            </g>
          );
        })}
        <line x1={pad.left} x2={W - pad.right} y1={pad.top + innerH} y2={pad.top + innerH} stroke="var(--text-secondary)" strokeWidth={1} />
        {data.length > 0 &&
          [0, Math.floor(data.length / 2), data.length - 1].map((i) => (
            <text
              key={i}
              x={pad.left + i * slot + slot / 2}
              y={H - 6}
              textAnchor={i === 0 ? "start" : i === data.length - 1 ? "end" : "middle"}
              fontSize={9}
              fill="var(--text-secondary)"
            >
              {fmt(data[i].day)}
            </text>
          ))}
      </svg>
      {hover !== null && data[hover] && (
        <div
          className="pointer-events-none absolute top-0 border border-tui-border bg-tui-bg px-2 py-1 text-[10px] text-tui-text shadow"
          style={{
            left: `${((pad.left + hover * slot + slot / 2) / W) * 100}%`,
            transform: `translateX(${hover > data.length / 2 ? "-100%" : "0"})`,
          }}
        >
          <div className="text-tui-text-muted">{fmt(data[hover].day)}</div>
          <div className="font-bold tabular-nums">{data[hover].count}</div>
        </div>
      )}
      <table className="sr-only">
        <caption>{label}</caption>
        <thead>
          <tr>
            <th>Day</th>
            <th>Count</th>
          </tr>
        </thead>
        <tbody>
          {data.map((d) => (
            <tr key={d.day}>
              <td>{d.day}</td>
              <td>{d.count}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </figure>
  );
}

/** A ranked breakdown: one hue, every row direct-labeled with its value. */
export function Breakdown({ rows, labels }: { rows: CountRow[]; labels?: Record<string, string> }) {
  const max = Math.max(1, ...rows.map((r) => r.count));
  const total = rows.reduce((s, r) => s + r.count, 0);
  if (rows.length === 0) return <p className="py-6 text-center text-[11px] uppercase text-tui-text-muted">No data yet</p>;
  return (
    <ul className="space-y-2.5">
      {rows.map((r) => (
        <li key={r.key}>
          <div className="mb-1 flex items-baseline justify-between gap-2 text-[11px]">
            <span className="truncate uppercase text-tui-text">{labels?.[r.key] ?? r.key}</span>
            <span className="tabular-nums text-tui-text-muted">
              {r.count.toLocaleString()}
              {total > 0 && <span className="ml-1.5 opacity-70">{Math.round((r.count / total) * 100)}%</span>}
            </span>
          </div>
          <div className="h-1.5 bg-tui-input">
            <div className="h-full rounded-r bg-tui-amber" style={{ width: `${(r.count / max) * 100}%` }} />
          </div>
        </li>
      ))}
    </ul>
  );
}
