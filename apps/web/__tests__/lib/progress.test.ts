import { describe, expect, it } from "vitest";
import { progressLabel } from "@/lib/progress";

describe("progress", () => {
  it("says the furthest episode ticked, whatever the order", () => {
    expect(progressLabel([[2, 1, 1, 0], [1, 9, 1, 0], [2, 3, 1, 0], [2, 2, 1, 0]])).toBe("S2 · E3");
  });

  it("says nothing without a regular episode", () => {
    expect(progressLabel(undefined)).toBeUndefined();
    expect(progressLabel([[0, 1, 1, 0]])).toBeUndefined();
  });
});
