"use client";

import React from "react";
import { usePathname } from "next/navigation";

/**
 * The route fade, used by every `template.tsx`. Keyed by the address, so going
 * forward and going back both fade in.
 */
export default function FadeIn({ children }: { children: React.ReactNode }) {
  const pathname = usePathname();
  return (
    <div key={pathname} className="fade-in">
      {children}
    </div>
  );
}
