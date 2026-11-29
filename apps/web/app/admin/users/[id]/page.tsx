"use client";

import Link from "next/link";
import { use } from "react";
import { useRouter } from "next/navigation";
import { ArrowLeft } from "lucide-react";
import { getAdminUser, listAuditLog } from "@/app/actions/admin";
import { useSession } from "@/components/SessionProvider";
import UserActions from "@/components/admin/UserActions";
import UserAvatar from "@/components/admin/UserAvatar";
import { Badge, Empty, ErrorNotice, LoadingRows, Panel, StatTile, formatDate, relativeTime, useAdminQuery } from "@/components/admin/ui";

export default function AdminUserPage({ params }: { params: Promise<{ id: string }> }) {
  const { id } = use(params);
  const router = useRouter();
  const { data: session } = useSession();
  const { data, error, refresh } = useAdminQuery(() => getAdminUser(id), id);
  const audit = useAdminQuery(() => listAuditLog({ targetId: id, limit: 20 }), id);

  return (
    <>
      <Link href="/admin/users" className="mb-6 inline-flex items-center gap-1.5 uppercase text-tui-text-muted hover:text-tui-text">
        <ArrowLeft className="h-3.5 w-3.5" aria-hidden /> All users
      </Link>
      {error && <ErrorNotice message={error} />}
      {!data && !error && <LoadingRows rows={8} />}
      {data && (
        <div className="space-y-6">
          <Panel>
            <div className="flex flex-col gap-4 md:flex-row md:items-center md:justify-between">
              <div className="flex items-center gap-4 min-w-0">
                <UserAvatar name={data.user.name} email={data.user.email} image={data.user.image} size={56} />
                <div className="min-w-0">
                  <h1 className="truncate text-lg font-bold">{data.user.name || data.user.email}</h1>
                  <p className="truncate text-tui-text-muted">
                    {data.user.email}
                    {data.user.handle && ` · @${data.user.handle}`}
                  </p>
                  <div className="mt-2 flex flex-wrap gap-1">
                    {data.user.role === "admin" ? <Badge tone="amber">Admin</Badge> : <Badge>User</Badge>}
                    {data.user.disabledAt ? (
                      <Badge tone="red">Suspended {formatDate(data.user.disabledAt)}</Badge>
                    ) : (
                      <Badge tone="green">Active</Badge>
                    )}
                  </div>
                </div>
              </div>
              <UserActions
                user={data.user}
                selfId={session?.user.id}
                onChanged={() => {
                  void refresh();
                  void audit.refresh();
                }}
                onDeleted={() => router.push("/admin/users")}
              />
            </div>
            <dl className="mt-5 grid grid-cols-2 gap-x-6 gap-y-2 border-t border-tui-border pt-4 text-[11px] sm:grid-cols-4">
              <div>
                <dt className="uppercase text-tui-text-muted">Joined</dt>
                <dd>{formatDate(data.user.createdAt, true)}</dd>
              </div>
              <div>
                <dt className="uppercase text-tui-text-muted">Last sign-in</dt>
                <dd>{relativeTime(data.user.lastLoginAt)}</dd>
              </div>
              <div>
                <dt className="uppercase text-tui-text-muted">Profile updated</dt>
                <dd>{formatDate(data.user.updatedAt, true)}</dd>
              </div>
              <div className="min-w-0">
                <dt className="uppercase text-tui-text-muted">ID</dt>
                <dd className="truncate" title={data.user.id}>{data.user.id}</dd>
              </div>
            </dl>
          </Panel>

          <div className="grid grid-cols-2 gap-3 md:grid-cols-4">
            <StatTile label="Library" value={data.counts.items} hint={`${data.counts.favorites} favorites`} tone="amber" />
            <StatTile label="Friends" value={data.counts.friends} hint={`${data.counts.pendingRequests} pending`} />
            <StatTile label="Messages" value={data.counts.messagesSent + data.counts.messagesReceived} hint={`${data.counts.messagesSent} sent`} />
            <StatTile label="Share links" value={data.counts.shareLinks} />
          </div>

          <div className="grid gap-6 xl:grid-cols-2">
            <Panel title="Recently updated titles">
              {data.recentItems.length === 0 ? (
                <Empty>Empty library</Empty>
              ) : (
                <ul className="divide-y divide-tui-border-muted">
                  {data.recentItems.map((it) => (
                    <li key={it.id} className="flex items-center justify-between gap-3 py-2">
                      <span className="min-w-0 truncate">
                        {it.favorite && <span className="mr-1 text-tui-amber" aria-label="favorite">★</span>}
                        {it.title}
                        {it.year && <span className="text-tui-text-muted"> ({it.year})</span>}
                      </span>
                      <span className="flex shrink-0 gap-1">
                        <Badge>{it.mediaType}</Badge>
                        <Badge tone={it.status === "watched" ? "green" : it.status === "pending" ? "purple" : "default"}>{it.status}</Badge>
                      </span>
                    </li>
                  ))}
                </ul>
              )}
            </Panel>
            <Panel title="Share links" accent="purple">
              {data.shareLinks.length === 0 ? (
                <Empty>No share links</Empty>
              ) : (
                <ul className="divide-y divide-tui-border-muted">
                  {data.shareLinks.map((l) => (
                    <li key={l.id} className="flex items-center justify-between gap-3 py-2">
                      <a href={`/share/${l.slug}`} target="_blank" rel="noreferrer" className="truncate hover:text-tui-amber">
                        /share/{l.slug}
                      </a>
                      <span className="shrink-0 text-tui-text-muted">{l.label || formatDate(l.createdAt)}</span>
                    </li>
                  ))}
                </ul>
              )}
            </Panel>
          </div>

          <Panel title="Admin history for this account" accent="red">
            {audit.data && audit.data.entries.length === 0 && <Empty>No admin actions yet</Empty>}
            {audit.data && audit.data.entries.length > 0 && (
              <ul className="divide-y divide-tui-border-muted">
                {audit.data.entries.map((e) => (
                  <li key={e.id} className="flex flex-wrap items-center justify-between gap-2 py-2">
                    <span>
                      <Badge tone="amber">{e.action}</Badge> <span className="text-tui-text-muted">by {e.actorEmail}</span>
                    </span>
                    <span className="text-tui-text-muted">{formatDate(e.createdAt, true)}</span>
                  </li>
                ))}
              </ul>
            )}
          </Panel>
        </div>
      )}
    </>
  );
}
