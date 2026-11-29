"use client";

import Link from "next/link";
import { getAdminStats } from "@/app/actions/admin";
import { Breakdown, DailyBars } from "@/components/admin/charts";
import { ErrorNotice, LoadingRows, PageHeader, Panel, RefreshButton, StatTile, relativeTime, useAdminQuery } from "@/components/admin/ui";
import { useState } from "react";

const MEDIA_LABELS = { movie: "Movies", tv: "TV shows", anime: "Anime" };
const STATUS_LABELS = { watched: "Watched", pending: "In progress", wishlist: "Wishlist" };

export default function AdminOverviewPage() {
  const [nonce, setNonce] = useState(0);
  // The first load may come from the 30s Redis cache; Refresh bypasses it.
  const { data, error, loading } = useAdminQuery(() => getAdminStats(nonce > 0), String(nonce));
  const n = (v: number | undefined) => (v ?? 0).toLocaleString();

  return (
    <>
      <PageHeader
        title="Overview"
        subtitle={data ? `Updated ${relativeTime(data.generatedAt)}` : "Platform health at a glance"}
        actions={<RefreshButton loading={loading} onClick={() => setNonce((v) => v + 1)} />}
      />
      {error && <ErrorNotice message={error} />}
      {!data && !error && <LoadingRows rows={6} />}
      {data && (
        <div className="space-y-6">
          <div className="grid grid-cols-2 gap-3 md:grid-cols-3 xl:grid-cols-6">
            <StatTile label="Users" value={n(data.users.total)} hint={`+${n(data.users.new7d)} this week`} tone="amber" />
            <StatTile label="Active (7d)" value={n(data.users.active7d)} hint="signed in" />
            <StatTile label="Library items" value={n(data.items.total)} hint={`+${n(data.items.new7d)} this week`} />
            <StatTile label="Messages" value={n(data.social.messages)} hint={`${n(data.social.messages7d)} this week`} />
            <StatTile label="Share links" value={n(data.shareLinks)} />
            <StatTile
              label="Suspended"
              value={n(data.users.suspended)}
              hint={`${n(data.users.admins)} admin${data.users.admins === 1 ? "" : "s"}`}
              tone={data.users.suspended > 0 ? "red" : "default"}
            />
          </div>

          <div className="grid gap-6 xl:grid-cols-2">
            <Panel title="Sign-ups · last 30 days" right={<span className="text-[10px] text-tui-text-muted">{n(data.users.new30d)} total</span>}>
              <DailyBars data={data.signups30d} label="Sign-ups per day" />
            </Panel>
            <Panel
              title="Titles added · last 30 days"
              accent="purple"
              right={<span className="text-[10px] text-tui-text-muted">{n(data.items30d.reduce((s, d) => s + d.count, 0))} total</span>}
            >
              <DailyBars data={data.items30d} label="Titles added per day" />
            </Panel>
          </div>

          <div className="grid gap-6 md:grid-cols-3">
            <Panel title="Library by type">
              <Breakdown rows={data.items.byMediaType} labels={MEDIA_LABELS} />
            </Panel>
            <Panel title="Library by status" accent="green">
              <Breakdown rows={data.items.byStatus} labels={STATUS_LABELS} />
            </Panel>
            <Panel title="Top genres" accent="purple">
              <Breakdown rows={data.topGenres} />
            </Panel>
          </div>

          <div className="grid gap-3 sm:grid-cols-2 xl:grid-cols-4">
            <StatTile label="Friendships" value={n(data.social.friendships)} hint={`${n(data.social.pendingRequests)} pending`} />
            <StatTile label="Handles claimed" value={n(data.users.withHandle)} hint={`of ${n(data.users.total)} users`} />
            <StatTile label="Media cache" value={n(data.mediaCache)} hint={<Link className="hover:underline" href="/admin/media-cache">inspect →</Link>} />
            <StatTile label="New users (30d)" value={n(data.users.new30d)} hint={<Link className="hover:underline" href="/admin/users?sort=newest">view →</Link>} />
          </div>
        </div>
      )}
    </>
  );
}
