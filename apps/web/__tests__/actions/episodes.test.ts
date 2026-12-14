import { beforeEach, describe, expect, it, vi } from "vitest";

const fetched = vi.fn();
vi.mock("@/lib/serverFetch", () => ({ authedFetch: (...args: unknown[]) => fetched(...args) }));

import { getEpisodes, markSeason, setEpisode } from "@/app/actions/episodes";

const answer = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status });

describe("episode actions", () => {
  beforeEach(() => fetched.mockReset());

  it("reads a show's episodes and ticks", async () => {
    fetched.mockResolvedValue(answer({ episodes: [{ season: 1, number: 1 }], watched: [[1, 1, 1, 5]], running: true }));
    expect(await getEpisodes("a b")).toEqual({ episodes: [{ season: 1, number: 1 }], watched: [[1, 1, 1, 5]] });
    expect(fetched).toHaveBeenCalledWith("/watchlist/a%20b/episodes", { cache: "no-store" });
  });

  it("ticks and unticks one episode", async () => {
    fetched.mockImplementation(async () => answer({ status: "pending", episodes: [] }));
    expect(await setEpisode("w1", 2, 3, true)).toEqual({ status: "pending", episodes: [] });
    await setEpisode("w1", 2, 3, false);
    expect(fetched.mock.calls.map(([path, init]) => [path, init.method])).toEqual([
      ["/watchlist/w1/episodes/2/3", "PUT"],
      ["/watchlist/w1/episodes/2/3", "DELETE"],
    ]);
  });

  it("marks a season, and unmarks it by naming its episodes", async () => {
    fetched.mockImplementation(async () => answer({ status: "watched", episodes: [] }));
    await markSeason("w1", 2, true, []);
    await markSeason("w1", 2, false, [1, 2]);
    expect(fetched.mock.calls.map(([, init]) => JSON.parse(init.body))).toEqual([
      { season: 2 },
      { episodes: [[2, 1], [2, 2]], watched: false },
    ]);
  });

  it("passes on why the server refused", async () => {
    fetched.mockImplementation(async () => answer({ detail: "Not aired." }, 409));
    expect(await setEpisode("w1", 1, 1, true)).toEqual({ error: "Not aired." });
    expect(await getEpisodes("w1")).toEqual({ error: "Not aired." });
  });
});
