"use client";

import React, { useEffect, useState } from "react";
import { getEpisodes, markSeason, setEpisode, type Ticked } from "@/app/actions/episodes";
import type { Episode, Tick } from "@/lib/types";

const seasonName = (season: number) => (season === 0 ? "Specials" : `Season ${season}`);
// Specials (season 0) sit last.
const rank = (season: number) => season || Infinity;
const button = "px-2 py-1 border border-tui-border uppercase text-[10px] text-tui-text-muted hover:text-tui-text disabled:opacity-50";

/** A saved show's seasons and episodes, with a tick each. Every tick is saved at once. */
export default function EpisodeList({ id, onTicked }: { id: string; onTicked: (ticked: Ticked) => void }) {
  const [episodes, setEpisodes] = useState<Episode[]>();
  const [ticks, setTicks] = useState<Tick[]>([]);
  const [chosen, setChosen] = useState<number>();
  const [error, setError] = useState<string>();
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    let current = true;
    getEpisodes(id)
      .then((result) => {
        if (!current) return;
        if ("error" in result) return setError(result.error);
        setEpisodes(result.episodes);
        setTicks(result.watched);
      })
      .catch(() => current && setError("Could not load the episodes"));
    return () => { current = false; };
  }, [id]);

  async function save(change: () => Promise<Ticked | { error: string }>) {
    setBusy(true);
    setError(undefined);
    try {
      const result = await change();
      if ("error" in result) return setError(result.error);
      setTicks(result.episodes);
      onTicked(result);
    } catch {
      setError("Could not save that episode");
    } finally {
      setBusy(false);
    }
  }

  const problem = error && <p role="alert" className="text-tui-red">{error}</p>;
  if (!episodes) return problem || <p role="status">Loading episodes…</p>;
  if (!episodes.length) return problem || <p>No list of episodes yet.</p>;

  const seasons = [...new Set(episodes.map((e) => e.season))].sort((a, b) => rank(a) - rank(b));
  const season = chosen ?? seasons[0];
  const shown = episodes.filter((e) => e.season === season);
  const watched = new Set(ticks.map(([s, n]) => `${s}:${n}`));
  const today = new Date().toISOString().slice(0, 10);

  return (
    <section aria-label="Episodes" className="space-y-2">
      {problem}
      <div className="flex flex-wrap gap-1">
        {seasons.map((s) => (
          <button type="button" key={s} aria-pressed={s === season} className={`${button} aria-pressed:text-tui-text aria-pressed:border-tui-text`} onClick={() => setChosen(s)}>
            {seasonName(s)}
          </button>
        ))}
      </div>
      <ul className="max-h-48 overflow-y-auto">
        {shown.map((e) => {
          const on = watched.has(`${e.season}:${e.number}`);
          return (
            <li key={e.number}>
              <label className="flex items-center gap-2 py-1">
                <input
                  type="checkbox"
                  checked={on}
                  disabled={busy || (!on && !!e.airDate && e.airDate > today)}
                  onChange={() => save(() => setEpisode(id, e.season, e.number, !on))}
                />
                <span>{e.number}. {e.name ?? `Episode ${e.number}`}</span>
              </label>
            </li>
          );
        })}
      </ul>
      <div className="flex gap-2">
        <button type="button" className={button} disabled={busy} onClick={() => save(() => markSeason(id, season, true, []))}>
          Mark season watched
        </button>
        <button type="button" className={button} disabled={busy} onClick={() => save(() => markSeason(id, season, false, shown.map((e) => e.number)))}>
          Unmark season
        </button>
      </div>
    </section>
  );
}
