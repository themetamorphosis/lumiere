/** Shapes returned by the Go API under /api/v1/admin. */

export type CountRow = { key: string; count: number };
export type DayRow = { day: string; count: number };

export type AdminStats = {
  users: {
    total: number;
    admins: number;
    suspended: number;
    new7d: number;
    new30d: number;
    active7d: number;
    withHandle: number;
  };
  items: { total: number; byMediaType: CountRow[]; byStatus: CountRow[]; new7d: number };
  social: { friendships: number; pendingRequests: number; messages: number; messages7d: number };
  shareLinks: number;
  mediaCache: number;
  signups30d: DayRow[];
  items30d: DayRow[];
  topGenres: CountRow[];
  generatedAt: string;
};

export type AdminUser = {
  id: string;
  email: string;
  name: string | null;
  image: string | null;
  handle: string | null;
  role: "user" | "admin";
  createdAt: string | null;
  updatedAt: string | null;
  disabledAt: string | null;
  lastLoginAt: string | null;
  itemCount: number;
};

export type Page<K extends string, T> = {
  [key in K]: T[];
} & { total: number; limit: number; offset: number; has_more: boolean };

export type AdminUserDetail = {
  user: AdminUser;
  counts: Record<
    | "items"
    | "favorites"
    | "friends"
    | "pendingRequests"
    | "messagesSent"
    | "messagesReceived"
    | "shareLinks",
    number
  >;
  itemsByMediaType: Record<string, number>;
  shareLinks: {
    id: string;
    slug: string;
    label: string | null;
    statuses: string[];
    mediaTypes: string[];
    favoritesOnly: boolean;
    createdAt: string | null;
  }[];
  recentItems: {
    id: string;
    title: string;
    mediaType: string;
    status: string;
    year: number | null;
    coverUrl: string | null;
    favorite: boolean;
    updatedAt: string | null;
  }[];
};

export type AdminShareLink = {
  id: string;
  slug: string;
  label: string | null;
  statuses: string[];
  mediaTypes: string[];
  favoritesOnly: boolean;
  createdAt: string | null;
  owner: { id: string; email: string; handle: string | null; name: string | null; suspended: boolean };
};

export type AdminMediaCacheEntry = {
  id: string;
  title: string;
  mediaType: string;
  year: number | null;
  coverUrl: string | null;
  genres: string[];
  description: string | null;
  runtime: number | null;
  tmdbId: number | null;
  updatedAt: string | null;
  fresh: boolean;
};

export type AuditEntry = {
  id: string;
  actorId: string | null;
  actorEmail: string;
  action: string;
  targetType: string;
  targetId: string | null;
  details: Record<string, unknown>;
  createdAt: string;
};

export type AdminSystem = {
  version: string;
  environment: string;
  goVersion: string;
  startedAt: string;
  uptimeSeconds: number;
  goroutines: number;
  memoryMB: number;
  queue: { pending: number; capacity: number };
  catalogue: { configured: boolean };
  mail: { configured: boolean };
  database: {
    ok: boolean;
    version: string;
    size: string;
    migrations: string[] | null;
    pool: { total: number; idle: number; inUse: number; max: number };
  };
  redis: { ok: boolean; info: Record<string, string> };
};

export type Result<T> = { data: T; error?: undefined } | { data?: undefined; error: string };
