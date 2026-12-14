"use server";

import { authedFetch } from "@/lib/serverFetch";
import { apiErrorMessage } from "@/lib/apiError";
import type { Episode, Status, Tick } from "@/lib/types";

export type EpisodeList = { episodes: Episode[]; watched: Tick[] };
export type Ticked = { status: Status; episodes: Tick[] };

const at = (id: string) => `/watchlist/${encodeURIComponent(id)}/episodes`;

async function changed(res: Response): Promise<Ticked | { error: string }> {
  if (!res.ok) return { error: await apiErrorMessage(res, "Could not save that episode") };
  const item = await res.json();
  return { status: item.status, episodes: item.episodes };
}

export async function getEpisodes(id: string): Promise<EpisodeList | { error: string }> {
  const res = await authedFetch(at(id), { cache: "no-store" });
  if (!res.ok) return { error: await apiErrorMessage(res, "Could not load the episodes") };
  const data = await res.json();
  return { episodes: data.episodes, watched: data.watched };
}

export async function setEpisode(id: string, season: number, number: number, watched: boolean) {
  return changed(await authedFetch(`${at(id)}/${Number(season)}/${Number(number)}`, { method: watched ? "PUT" : "DELETE" }));
}

export async function markSeason(id: string, season: number, watched: boolean, numbers: number[]) {
  // Taking ticks back names them, so it works even without the catalogue's list.
  const body = watched ? { season } : { episodes: numbers.map((number) => [season, number]), watched };
  return changed(await authedFetch(`${at(id)}/mark`, { method: "POST", body: JSON.stringify(body) }));
}
