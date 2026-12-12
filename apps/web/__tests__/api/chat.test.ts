import { describe, it, expect, vi, beforeEach } from "vitest";

vi.mock("@/lib/serverFetch", () => ({
  fetchWithSession: vi.fn(),
  SERVER_API_BASE: "http://127.0.0.1:8000/api/v1",
}));

import { GET, POST } from "@/app/api/chat/route";
import { fetchWithSession } from "@/lib/serverFetch";

/** The API's /ai/chat answer: one JSON event per `data:` line. */
function apiStream(events: unknown[], status = 200): Response {
  const enc = new TextEncoder();
  const body = new ReadableStream({
    start(controller) {
      for (const e of events) controller.enqueue(enc.encode(`data: ${JSON.stringify(e)}\n\n`));
      controller.close();
    },
  });
  return new Response(body, { status, headers: { "Content-Type": "text/event-stream" } });
}

const text = (t: string) => ({ type: "text", text: t });
const done = { type: "done" };

function chatRequest(body: unknown = { messages: [{ role: "user", content: "hi" }] }) {
  return new Request("http://localhost:3000/api/chat", {
    method: "POST",
    body: typeof body === "string" ? body : JSON.stringify(body),
  });
}

async function readAll(res: Response): Promise<string> {
  return await new Response(res.body).text();
}

function answer(response: Response) {
  vi.mocked(fetchWithSession).mockResolvedValueOnce({ response });
}

describe("/api/chat", () => {
  beforeEach(() => {
    vi.mocked(fetchWithSession).mockReset();
  });

  describe("GET", () => {
    it("reports whether the API has an assistant configured", async () => {
      answer(Response.json({ enabled: true }));
      const res = await GET();
      expect(await res.json()).toEqual({ enabled: true });
      expect(res.headers.get("Cache-Control")).toBe("no-store");
      expect(fetchWithSession).toHaveBeenCalledWith("/ai/status", expect.anything());
    });

    it("says disabled when the API cannot say", async () => {
      answer(new Response("down", { status: 500 }));
      expect(await (await GET()).json()).toEqual({ enabled: false });
      vi.mocked(fetchWithSession).mockRejectedValueOnce(new Error("offline"));
      expect(await (await GET()).json()).toEqual({ enabled: false });
      answer(Response.json({ enabled: "yes" }));
      expect(await (await GET()).json()).toEqual({ enabled: false });
    });
  });

  describe("POST", () => {
    it("forwards the conversation to the API's one implementation", async () => {
      answer(apiStream([text("Hello "), text("there."), done]));
      const body = { messages: [{ role: "user", content: "hi" }] };
      const out = await readAll(await POST(chatRequest(body)));
      expect(out).toBe("Hello there.");
      const [endpoint, init] = vi.mocked(fetchWithSession).mock.calls[0];
      expect(endpoint).toBe("/ai/chat");
      expect(init?.method).toBe("POST");
      expect(init?.body).toBe(JSON.stringify(body));
    });

    it("streams the answer as plain text, leaving tool events to the apps that draw them", async () => {
      answer(apiStream([
        { type: "tool", id: "c1", name: "getUserLibrary", arguments: {}, result: { library: [] } },
        text("You watched nothing."),
        done,
      ]));
      const res = await POST(chatRequest());
      expect(res.headers.get("Content-Type")).toBe("text/plain; charset=utf-8");
      expect(await readAll(res)).toBe("You watched nothing.");
    });

    it("shows a stream error in the text", async () => {
      answer(apiStream([text("Half"), { type: "error", message: "The AI provider returned 502." }]));
      expect(await readAll(await POST(chatRequest()))).toBe("Half[Error: The AI provider returned 502.]");
    });

    it("says so when the stream is cut before it finishes", async () => {
      answer(apiStream([text("Half")]));
      expect(await readAll(await POST(chatRequest()))).toBe("Half[Error: the connection was interrupted. Please try again.]");
    });

    it("handles events split across network chunks and ignores noise", async () => {
      const enc = new TextEncoder();
      const parts = ['data: {"type":"te', 'xt","text":"ok"}\n\n: ping\n\ndata: nope\n\n', 'data: {"type":"done"}\n\n'];
      const body = new ReadableStream({
        start(c) {
          for (const p of parts) c.enqueue(enc.encode(p));
          c.close();
        },
      });
      answer(new Response(body, { status: 200 }));
      expect(await readAll(await POST(chatRequest()))).toBe("ok");
    });

    it("keeps a final event that has no trailing blank line", async () => {
      const body = new ReadableStream({
        start(c) {
          c.enqueue(new TextEncoder().encode('data: {"type":"text","text":"tail"}\n\ndata: {"type":"done"}'));
          c.close();
        },
      });
      answer(new Response(body, { status: 200 }));
      expect(await readAll(await POST(chatRequest()))).toBe("tail");
    });

    it.each([
      [401, "Unauthorized", 401],
      [503, "AI assistant is unavailable", 503],
      [422, "Invalid request body", 400],
      [500, "Session service unavailable", 503],
    ])("maps the API's status $0", async (apiStatus, message, status) => {
      answer(Response.json({ detail: "x" }, { status: apiStatus }));
      const res = await POST(chatRequest());
      expect(res.status).toBe(status);
      expect(await res.text()).toBe(message);
    });

    it("passes the rate limit through with its Retry-After", async () => {
      answer(new Response("{}", { status: 429, headers: { "Retry-After": "42" } }));
      const res = await POST(chatRequest());
      expect(res.status).toBe(429);
      expect(res.headers.get("Retry-After")).toBe("42");
      answer(new Response("{}", { status: 429 }));
      expect((await POST(chatRequest())).headers.get("Retry-After")).toBe("60");
    });

    it("reports an unreachable API without leaking detail", async () => {
      vi.mocked(fetchWithSession).mockRejectedValueOnce(new Error("connect ECONNREFUSED 10.0.0.5:8000"));
      const res = await POST(chatRequest());
      expect(res.status).toBe(503);
      expect(await res.text()).not.toContain("ECONNREFUSED");
    });

    it("turns a stream that fails while reading into a message", async () => {
      let pulls = 0;
      const body = new ReadableStream({
        pull(c) {
          if (pulls++ === 0) c.enqueue(new TextEncoder().encode('data: {"type":"text","text":"a"}\n\n'));
          else c.error(new Error("socket hang up 10.0.0.5"));
        },
      });
      answer(new Response(body, { status: 200 }));
      const out = await readAll(await POST(chatRequest()));
      expect(out).toContain("a[Error: ");
      expect(out).not.toContain("10.0.0.5");
    });

    it("stops reading the API when the browser goes away", async () => {
      const upstream = apiStream([text("a")]);
      const cancel = vi.spyOn(upstream.body!, "getReader");
      answer(upstream);
      const res = await POST(chatRequest());
      await res.body!.cancel();
      expect(cancel).toHaveBeenCalled();
      expect(upstream.body!.locked).toBe(true);
    });

    it("fails closed when the API sends no body", async () => {
      answer(new Response(null, { status: 200 }));
      const res = await POST(chatRequest());
      expect(res.status).toBe(503);
    });
  });
});
