import { describe, it, expect, vi, beforeEach, afterEach } from "vitest";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import ExportButton from "@/components/ExportButton";
import type { Item } from "@/lib/types";

const heat: Item = {
  id: "a", title: "Heat", mediaType: "movie", status: "watched", favorite: false, createdAt: 1, updatedAt: 1,
};

const read = (blob: Blob) =>
  new Promise<string>((resolve) => {
    const reader = new FileReader();
    reader.onload = () => resolve(String(reader.result));
    reader.readAsText(blob);
  });

describe("ExportButton", () => {
  const saved: { name: string; href: string }[] = [];
  const blobs: Blob[] = [];
  const revoke = vi.fn();

  beforeEach(() => {
    saved.length = 0;
    blobs.length = 0;
    revoke.mockClear();
    URL.createObjectURL = vi.fn((blob: Blob) => {
      blobs.push(blob);
      return "blob:library";
    });
    URL.revokeObjectURL = revoke;
    vi.spyOn(HTMLAnchorElement.prototype, "click").mockImplementation(function (this: HTMLAnchorElement) {
      saved.push({ name: this.download, href: this.href });
    });
  });

  afterEach(() => vi.restoreAllMocks());

  it("downloads the whole library as a backup file", async () => {
    render(<ExportButton items={[heat]} complete />);
    await userEvent.click(screen.getByRole("button", { name: "Export library" }));

    expect(saved).toEqual([{ name: expect.stringMatching(/^lumiere-backup-\d{4}-\d{2}-\d{2}\.json$/), href: "blob:library" }]);
    expect(blobs[0].type).toBe("application/json");
    expect(JSON.parse(await read(blobs[0]))).toMatchObject({ format: "lumiere-backup", items: [{ title: "Heat" }] });
    expect(revoke).toHaveBeenCalledWith("blob:library");
  });

  it("waits for the whole library, so a file never holds only part of it", async () => {
    render(<ExportButton items={[heat]} complete={false} />);
    const button = screen.getByRole("button", { name: "Export library" });
    expect(button).toBeDisabled();
    expect(button).toHaveAttribute("title", "Available once the whole library has loaded");
    await userEvent.click(button);
    expect(saved).toEqual([]);
  });
});
