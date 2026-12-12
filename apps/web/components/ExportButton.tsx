"use client";

import { backupName, libraryBackup } from "@/lib/libraryExport";
import type { Item } from "@/lib/types";

/** Saves the library as a file the importer and the Android app can read. */
export default function ExportButton({
  items,
  complete,
  className,
}: {
  items: Item[];
  /** Whether `items` is the whole library. */
  complete: boolean;
  className?: string;
}) {
  function download() {
    const now = new Date();
    const url = URL.createObjectURL(new Blob([libraryBackup(items, now)], { type: "application/json" }));
    const link = document.createElement("a");
    link.href = url;
    link.download = backupName(now);
    link.click();
    URL.revokeObjectURL(url);
  }

  return (
    <button
      type="button"
      onClick={download}
      disabled={!complete}
      title={complete ? undefined : "Available once the whole library has loaded"}
      className={className}
    >
      Export library
    </button>
  );
}
