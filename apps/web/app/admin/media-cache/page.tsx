"use client";

import { useState } from "react";
import { toast } from "sonner";
import { deleteMediaCacheEntry, flushCache, listMediaCache } from "@/app/actions/admin";
import {
  Badge,
  Button,
  ConfirmDialog,
  Empty,
  ErrorNotice,
  LoadingRows,
  PageHeader,
  Pager,
  Panel,
  RefreshButton,
  SearchInput,
  Select,
  TableWrap,
  relativeTime,
  td,
  th,
  useAdminQuery,
} from "@/components/admin/ui";

const LIMIT = 25;
type Scope = "catalogue" | "stats" | "all";

export default function AdminMediaCachePage() {
  const [q, setQ] = useState("");
  const [mediaType, setMediaType] = useState("");
  const [offset, setOffset] = useState(0);
  const [flushing, setFlushing] = useState<Scope | null>(null);
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState<string | null>(null);
  const { data, error, loading, refresh } = useAdminQuery(
    () => listMediaCache({ q, mediaType, limit: LIMIT, offset }),
    `${q}:${mediaType}:${offset}`,
  );

  const remove = async (id: string, title: string) => {
    const res = await deleteMediaCacheEntry(id);
    if (res.error) return toast.error(res.error);
    toast.success(`"${title}" will be refetched on next lookup`);
    void refresh();
  };

  const flush = async () => {
    if (!flushing) return;
    setBusy(true);
    const res = await flushCache(flushing);
    setBusy(false);
    if (res.error) return setErr(res.error);
    toast.success("Redis cache flushed");
    setFlushing(null);
  };

  return (
    <>
      <PageHeader
        title="Media cache"
        subtitle="Shared metadata in Postgres · catalogue responses in Redis"
        actions={
          <>
            <RefreshButton loading={loading} onClick={refresh} />
            <Button onClick={() => { setErr(null); setFlushing("catalogue"); }}>Flush TMDB cache</Button>
            <Button variant="danger" onClick={() => { setErr(null); setFlushing("all"); }}>Flush all Redis</Button>
          </>
        }
      />
      <Panel>
        <div className="mb-4 flex flex-wrap items-center gap-2">
          <SearchInput
            value={q}
            onChange={(v) => {
              setQ(v);
              setOffset(0);
            }}
            placeholder="Title"
          />
          <Select
            label="Type"
            value={mediaType}
            onChange={(v) => {
              setMediaType(v);
              setOffset(0);
            }}
            options={[
              { value: "", label: "All types" },
              { value: "movie", label: "Movies" },
              { value: "tv", label: "TV" },
              { value: "anime", label: "Anime" },
            ]}
          />
        </div>
        {error && <ErrorNotice message={error} />}
        {!data && !error && <LoadingRows />}
        {data && data.entries.length === 0 && <Empty>The cache is empty</Empty>}
        {data && data.entries.length > 0 && (
          <>
            <TableWrap>
              <thead>
                <tr>
                  <th className={th}>Title</th>
                  <th className={th}>Type</th>
                  <th className={th}>Has</th>
                  <th className={th}>Refreshed</th>
                  <th className={`${th} text-right`}>Actions</th>
                </tr>
              </thead>
              <tbody>
                {data.entries.map((m) => (
                  <tr key={m.id}>
                    <td className={td}>
                      <span className="font-bold">{m.title}</span>
                      {m.year && <span className="text-tui-text-muted"> ({m.year})</span>}
                      {m.tmdbId && <div className="text-[10px] text-tui-text-muted">TMDB {m.tmdbId}</div>}
                    </td>
                    <td className={td}>
                      <Badge>{m.mediaType}</Badge>
                    </td>
                    <td className={`${td} text-tui-text-muted`}>
                      {[m.coverUrl && "poster", m.runtime != null && `${m.runtime}m`, m.genres.length > 0 && `${m.genres.length} genres`, m.description && "synopsis"]
                        .filter(Boolean)
                        .join(" · ") || "—"}
                    </td>
                    <td className={`${td} whitespace-nowrap`}>
                      {m.fresh ? <Badge tone="green">Fresh</Badge> : <Badge tone="red">Expired</Badge>}{" "}
                      <span className="text-tui-text-muted">{relativeTime(m.updatedAt)}</span>
                    </td>
                    <td className={`${td} text-right`}>
                      <Button onClick={() => remove(m.id, m.title)}>Evict</Button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </TableWrap>
            <Pager offset={offset} limit={LIMIT} total={data.total} onChange={setOffset} />
          </>
        )}
      </Panel>
      <ConfirmDialog
        open={flushing !== null}
        title={flushing === "all" ? "Flush all Redis caches" : "Flush TMDB cache"}
        body={
          flushing === "all"
            ? "Clears catalogue responses, admin stats and unread counters. Rate-limit windows are kept. Everything rebuilds on demand; the next requests are slower."
            : "Clears cached search, trending, popular and detail responses. They refetch from TMDB on demand."
        }
        confirmLabel="Flush"
        danger={flushing === "all"}
        busy={busy}
        error={err}
        onConfirm={flush}
        onCancel={() => setFlushing(null)}
      />
    </>
  );
}
