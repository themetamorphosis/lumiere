import { beforeEach, describe, expect, it, vi } from "vitest";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import EpisodeList from "@/components/EpisodeList";

const actions = vi.hoisted(() => ({ getEpisodes: vi.fn(), setEpisode: vi.fn(), markSeason: vi.fn() }));
vi.mock("@/app/actions/episodes", () => actions);

const list = {
  episodes: [
    { season: 0, number: 1, name: "Extra" },
    { season: 1, number: 1, name: "Pilot", airDate: "2020-01-01" },
    { season: 1, number: 2, airDate: "2999-01-01" },
    { season: 2, number: 1, name: "Return" },
  ],
  watched: [] as number[][],
};

describe("EpisodeList", () => {
  beforeEach(() => {
    vi.resetAllMocks();
    actions.getEpisodes.mockResolvedValue(list);
  });

  it("ticks and unticks, and hands back where the show stands", async () => {
    const onTicked = vi.fn();
    const ticked = { status: "pending", episodes: [[1, 1, 1, 5]] };
    actions.setEpisode.mockResolvedValueOnce(ticked).mockResolvedValueOnce({ status: "pending", episodes: [] });
    render(<EpisodeList id="w1" onTicked={onTicked} />);
    const pilot = await screen.findByRole("checkbox", { name: "1. Pilot" });
    expect(screen.getByRole("checkbox", { name: "2. Episode 2" })).toBeDisabled();
    await userEvent.click(pilot);
    expect(actions.setEpisode).toHaveBeenLastCalledWith("w1", 1, 1, true);
    expect(pilot).toBeChecked();
    expect(onTicked).toHaveBeenCalledWith(ticked);
    await userEvent.click(pilot);
    expect(actions.setEpisode).toHaveBeenLastCalledWith("w1", 1, 1, false);
    expect(pilot).not.toBeChecked();
  });

  it("shows one season at a time, specials last, and marks a whole one", async () => {
    actions.markSeason.mockResolvedValue({ status: "pending", episodes: [] });
    render(<EpisodeList id="w1" onTicked={vi.fn()} />);
    await screen.findByRole("checkbox", { name: "1. Pilot" });
    expect(screen.getAllByRole("button", { pressed: false }).map((b) => b.textContent)).toEqual(["Season 2", "Specials"]);
    await userEvent.click(screen.getByRole("button", { name: "Season 2" }));
    await userEvent.click(screen.getByRole("button", { name: "Mark season watched" }));
    expect(actions.markSeason).toHaveBeenLastCalledWith("w1", 2, true, []);
    await userEvent.click(screen.getByRole("button", { name: "Unmark season" }));
    expect(actions.markSeason).toHaveBeenLastCalledWith("w1", 2, false, [1]);
  });

  it("says why a change or the list failed", async () => {
    actions.setEpisode.mockResolvedValueOnce({ error: "Not aired." }).mockRejectedValueOnce(new Error("down"));
    render(<EpisodeList id="w1" onTicked={vi.fn()} />);
    const pilot = await screen.findByRole("checkbox", { name: "1. Pilot" });
    await userEvent.click(pilot);
    expect(screen.getByRole("alert")).toHaveTextContent("Not aired.");
    await userEvent.click(pilot);
    expect(screen.getByRole("alert")).toHaveTextContent("Could not save that episode");
  });

  it.each([
    ["an error answer", () => actions.getEpisodes.mockResolvedValue({ error: "Gone." }), "Gone."],
    ["a failed request", () => actions.getEpisodes.mockRejectedValue(new Error("down")), "Could not load the episodes"],
    ["an empty list", () => actions.getEpisodes.mockResolvedValue({ episodes: [], watched: [] }), "No list of episodes yet."],
  ])("handles %s", async (_name, arrange, said) => {
    arrange();
    render(<EpisodeList id="w1" onTicked={vi.fn()} />);
    expect(await screen.findByText(said)).toBeInTheDocument();
  });

  it("drops an answer that arrives after it has gone", async () => {
    let answer: (value: unknown) => void = () => {};
    let fail: (error: Error) => void = () => {};
    actions.getEpisodes
      .mockReturnValueOnce(new Promise((resolve) => { answer = resolve; }))
      .mockReturnValueOnce(new Promise((_, reject) => { fail = reject; }));
    render(<EpisodeList id="w1" onTicked={vi.fn()} />).unmount();
    render(<EpisodeList id="w2" onTicked={vi.fn()} />).unmount();
    answer(list);
    fail(new Error("late"));
    await Promise.resolve();
    expect(screen.queryByRole("checkbox")).not.toBeInTheDocument();
  });
});
