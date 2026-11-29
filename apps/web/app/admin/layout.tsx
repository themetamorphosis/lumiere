import type { Metadata } from "next";
import AdminShell from "@/components/admin/AdminShell";

export const metadata: Metadata = {
  title: "Admin · Lumière",
  robots: { index: false, follow: false },
};

/**
 * /admin is gated three times: middleware requires a session cookie,
 * AdminShell hides itself unless the session's role is "admin", and the API
 * answers 404 to every /admin call from anyone else. Only the last one is a
 * security boundary; the first two keep non-admins from seeing a broken page.
 */
export default function AdminLayout({ children }: { children: React.ReactNode }) {
  return <AdminShell>{children}</AdminShell>;
}
