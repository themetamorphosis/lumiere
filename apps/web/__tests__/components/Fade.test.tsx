import { render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import FadeIn from "@/components/ui/FadeIn";
import Loading from "@/components/ui/Loading";

const path = vi.hoisted(() => ({ value: "/library/movies" }));
vi.mock("next/navigation", () => ({ usePathname: () => path.value }));

describe("Loading", () => {
  it("announces what is loading and fades in", () => {
    render(<Loading />);
    const status = screen.getByRole("status", { name: "Loading" });
    expect(status.className).toContain("fade-in");
  });

  it("takes its own label and layout", () => {
    render(<Loading label="Loading profile" className="min-h-screen" />);
    expect(screen.getByRole("status", { name: "Loading profile" }).className).toContain("min-h-screen");
  });
});

describe("FadeIn", () => {
  it("replays the fade for every page, going forward or back", () => {
    const { container, rerender } = render(<FadeIn>page</FadeIn>);
    const first = container.firstChild;
    expect((first as HTMLElement).className).toBe("fade-in");
    path.value = "/library/tv";
    rerender(<FadeIn>page</FadeIn>);
    expect(container.firstChild).not.toBe(first);
  });
});
