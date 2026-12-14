import type { Tick } from "@/lib/types";

/** The furthest episode ticked, as "S2 · E5". Specials never count. */
export function progressLabel(ticks: Tick[] | undefined): string | undefined {
  const regular = (ticks ?? []).filter(([season]) => season > 0);
  if (!regular.length) return undefined;
  const [season, number] = regular.reduce((far, tick) =>
    tick[0] > far[0] || (tick[0] === far[0] && tick[1] > far[1]) ? tick : far);
  return `S${season} · E${number}`;
}
