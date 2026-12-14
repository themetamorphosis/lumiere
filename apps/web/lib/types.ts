export type MediaType = "movie" | "tv" | "anime";
export type Status = "watched" | "pending" | "wishlist";

/** One watched episode: season, number, plays and when last, in milliseconds. */
export type Tick = [season: number, number: number, plays: number, lastAt: number];

export type Episode = { season: number; number: number; name?: string | null; airDate?: string | null };

export type Item = {
  id: string;
  title: string;
  mediaType: MediaType;
  tmdbId?: number;
  status: Status;
  favorite: boolean;
  genres?: string[];
  notes?: string;
  description?: string;

  year?: number;
  endYear?: number;
  running?: boolean;

  coverUrl?: string;
  runtime?: number;   // total runtime in minutes (cached from TMDB)

  tvmazeId?: number;
  malId?: number;
  /** Episodes per season, for a show typed by hand. */
  seasons?: number[];
  /** When a film was watched, in epoch milliseconds. */
  watchedAt?: number[];
  episodes?: Tick[];

  createdAt: number;
  updatedAt: number;
};

export type LibraryLoad = {
  items: Item[];
  state: "complete" | "partial" | "error";
  message?: string;
};

export type ImportOutcome = "imported" | "duplicate" | "unconfirmed";

export type ImportResult = {
  imported: number;
  skipped: number;
  failed: number;
  results: ImportOutcome[];
};

/** Another user as they appear to you. Never carries an email. */
export type PublicUser = {
  id: string;
  handle?: string;
  name?: string;
  image?: string;
};

export type Friend = {
  user: PublicUser;
  friendshipId: string;
  since?: string;
  unread: number;
};

export type FriendRequest = {
  id: string;
  user: PublicUser;
  createdAt?: string;
};

export type FriendsOverview = {
  friends: Friend[];
  incoming: FriendRequest[];
  outgoing: FriendRequest[];
};

export type Relationship = "none" | "friends" | "incoming" | "outgoing" | "self";

export type UserSearchResult = PublicUser & { relationship: Relationship };

/** A title recommended inside a message — snapshotted at send time. */
export type MessageAttachment = {
  title: string;
  mediaType: MediaType;
  year?: number;
  coverUrl?: string;
};

export type ChatMessage = {
  id: string;
  senderId: string;
  recipientId: string;
  body?: string;
  attachment?: MessageAttachment;
  readAt?: string;
  createdAt?: string;
};

export type Conversation = {
  user: PublicUser;
  lastMessage?: ChatMessage;
  unread: number;
};

/** A share link as its owner sees it. */
export type ShareLink = {
  id: string;
  slug: string;
  label?: string;
  /** Empty means "no filter on this dimension", not "nothing". */
  statuses: Status[];
  mediaTypes: MediaType[];
  favoritesOnly: boolean;
  createdAt?: string;
  updatedAt?: string;
};

/** A watchlist item as an anonymous visitor sees it — no `notes`, no `userId`. */
export type PublicItem = Omit<Item, "notes" | "episodes" | "watchedAt"> & {
  episodesWatched?: number;
  lastEpisode?: { season: number; number: number } | null;
};

export type PublicWatchlist = {
  slug: string;
  label?: string;
  owner: { name?: string; image?: string };
  filters: {
    statuses: Status[];
    mediaTypes: MediaType[];
    favoritesOnly: boolean;
  };
  items: PublicItem[];
  total: number;
};
