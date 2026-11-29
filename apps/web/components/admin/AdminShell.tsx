"use client";

import Link from "next/link";
import { usePathname } from "next/navigation";
import {
  ArrowLeft,
  Database,
  Gauge,
  Link2,
  Loader2,
  ScrollText,
  Server,
  Shield,
  Users,
} from "lucide-react";
import { useSession } from "@/components/SessionProvider";

const NAV = [
  { href: "/admin", label: "Overview", icon: Gauge },
  { href: "/admin/users", label: "Users", icon: Users },
  { href: "/admin/share-links", label: "Share links", icon: Link2 },
  { href: "/admin/media-cache", label: "Media cache", icon: Database },
  { href: "/admin/audit-log", label: "Audit log", icon: ScrollText },
  { href: "/admin/system", label: "System", icon: Server },
];

export default function AdminShell({ children }: { children: React.ReactNode }) {
  const pathname = usePathname();
  const { data: session, status } = useSession();

  if (status === "loading") {
    return (
      <div className="flex min-h-screen items-center justify-center bg-tui-bg text-tui-text-muted">
        <Loader2 className="h-5 w-5 animate-spin" aria-label="Loading" />
      </div>
    );
  }

  if (session?.user?.role !== "admin") {
    // Same answer as the API: the admin surface isn't advertised.
    return (
      <main className="flex min-h-screen flex-col items-center justify-center gap-4 bg-tui-bg px-4 font-mono text-tui-text">
        <p className="text-4xl font-bold">404</p>
        <p className="uppercase text-tui-text-muted text-xs">[ This page could not be found ]</p>
        <Link href="/dashboard" className="text-xs uppercase text-tui-amber hover:underline">
          Back to dashboard
        </Link>
      </main>
    );
  }

  const active = (href: string) => (href === "/admin" ? pathname === "/admin" : pathname?.startsWith(href));

  return (
    <div className="min-h-screen bg-tui-bg font-mono text-xs text-tui-text">
      <header className="sticky top-0 z-30 border-b border-tui-border bg-tui-panel/95 backdrop-blur">
        <div className="mx-auto flex max-w-[1400px] items-center justify-between gap-3 px-4 py-3">
          <div className="flex items-center gap-2 min-w-0">
            <Shield className="h-4 w-4 shrink-0 text-tui-amber" aria-hidden />
            <span className="truncate font-bold uppercase tracking-wider">Lumière admin</span>
          </div>
          <div className="flex items-center gap-3 min-w-0">
            <span className="hidden truncate text-tui-text-muted sm:inline">{session.user.email}</span>
            <Link
              href="/dashboard"
              className="inline-flex shrink-0 items-center gap-1.5 uppercase text-tui-text-muted hover:text-tui-text"
            >
              <ArrowLeft className="h-3.5 w-3.5" aria-hidden /> App
            </Link>
          </div>
        </div>
        {/* Mobile: horizontal tab strip */}
        <nav aria-label="Admin sections" className="overflow-x-auto border-t border-tui-border lg:hidden">
          <ul className="flex min-w-max gap-1 px-2 py-1.5">
            {NAV.map(({ href, label, icon: Icon }) => (
              <li key={href}>
                <Link
                  href={href}
                  aria-current={active(href) ? "page" : undefined}
                  className={`flex items-center gap-1.5 px-3 py-1.5 uppercase ${
                    active(href) ? "bg-tui-amber text-tui-bg" : "text-tui-text-muted hover:text-tui-text"
                  }`}
                >
                  <Icon className="h-3.5 w-3.5" aria-hidden /> {label}
                </Link>
              </li>
            ))}
          </ul>
        </nav>
      </header>

      <div className="mx-auto flex max-w-[1400px] gap-6 px-4 py-6 lg:py-8">
        <nav aria-label="Admin sections" className="hidden w-52 shrink-0 lg:block">
          <ul className="sticky top-20 space-y-1">
            {NAV.map(({ href, label, icon: Icon }) => (
              <li key={href}>
                <Link
                  href={href}
                  aria-current={active(href) ? "page" : undefined}
                  className={`flex items-center gap-2 border px-3 py-2 uppercase transition-colors ${
                    active(href)
                      ? "border-tui-amber bg-tui-amber text-tui-bg"
                      : "border-transparent text-tui-text-muted hover:border-tui-border hover:text-tui-text"
                  }`}
                >
                  <Icon className="h-3.5 w-3.5" aria-hidden /> {label}
                </Link>
              </li>
            ))}
          </ul>
        </nav>
        <main id="main-content" className="min-w-0 flex-1">
          {children}
        </main>
      </div>
    </div>
  );
}
