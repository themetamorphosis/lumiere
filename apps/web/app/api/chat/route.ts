import { fetchWithSession } from "@/lib/serverFetch";

/** A whole answer can take several model round-trips. */
export const maxDuration = 120;
const CHAT_TIMEOUT_MS = 120_000;

const INTERRUPTED = "[Error: the connection was interrupted. Please try again.]";

const STATUS_MESSAGES: Record<number, [number, string]> = {
  401: [401, "Unauthorized"],
  422: [400, "Invalid request body"],
  503: [503, "AI assistant is unavailable"],
};

/**
 * The assistant lives in the API (`POST /ai/chat`), which owns the model
 * provider, the tools, the input caps and the rate limit, so the web and the
 * Android app get the same answers. This route only adds the browser's
 * session and turns the API's event stream into the plain text the chat box
 * renders.
 */
export async function GET() {
  const headers = { "Cache-Control": "no-store" };
  try {
    const { response } = await fetchWithSession("/ai/status", { cache: "no-store" });
    if (!response.ok) return Response.json({ enabled: false }, { headers });
    const { enabled } = await response.json();
    return Response.json({ enabled: enabled === true }, { headers });
  } catch {
    return Response.json({ enabled: false }, { headers });
  }
}

export async function POST(req: Request) {
  let upstream: Response;
  try {
    ({ response: upstream } = await fetchWithSession("/ai/chat", {
      method: "POST",
      body: await req.text(),
      signal: AbortSignal.timeout(CHAT_TIMEOUT_MS),
    }));
  } catch {
    return new Response("Session service unavailable", { status: 503 });
  }

  if (upstream.status === 429) {
    return new Response("Too many requests", {
      status: 429,
      headers: { "Retry-After": upstream.headers.get("Retry-After") ?? "60" },
    });
  }
  if (!upstream.ok || !upstream.body) {
    const [status, message] = STATUS_MESSAGES[upstream.status] ?? [503, "Session service unavailable"];
    return new Response(message, { status: upstream.ok ? 503 : status });
  }

  return new Response(toPlainText(upstream.body), {
    headers: { "Content-Type": "text/plain; charset=utf-8", "Transfer-Encoding": "chunked" },
  });
}

/** Text events become text; an error event becomes a bracketed line; a stream
 *  that ends without `done` or `error` was cut, and says so. */
function toPlainText(source: ReadableStream<Uint8Array>): ReadableStream<Uint8Array> {
  const encoder = new TextEncoder();
  const decoder = new TextDecoder();
  const reader = source.getReader();
  let buffer = "";
  let finished = false;

  const handle = (line: string, emit: (s: string) => void) => {
    if (!line.startsWith("data: ")) return;
    let event: { type?: string; text?: string; message?: string };
    try {
      event = JSON.parse(line.slice(6));
    } catch {
      return;
    }
    if (event.type === "text" && event.text) emit(event.text);
    if (event.type === "error") {
      finished = true;
      emit(`[Error: ${event.message}]`);
    }
    if (event.type === "done") finished = true;
  };

  return new ReadableStream({
    // pull() must enqueue or close before it returns: a pull that settles with
    // nothing queued is not called again, so keep reading until there is output.
    async pull(controller) {
      let emitted = false;
      let ended = false;
      const emit = (s: string) => {
        emitted = true;
        controller.enqueue(encoder.encode(s));
      };
      try {
        while (!emitted && !ended) {
          const { done, value } = await reader.read();
          if (done) {
            handle(buffer.trim(), emit);
            if (!finished) emit(INTERRUPTED);
            ended = true;
          } else {
            buffer += decoder.decode(value, { stream: true });
            const lines = buffer.split("\n");
            buffer = lines.pop() as string;
            for (const line of lines) handle(line.trim(), emit);
          }
        }
      } catch {
        emit(INTERRUPTED);
        ended = true;
      }
      if (ended) controller.close();
    },
    cancel: () => reader.cancel(),
  });
}
