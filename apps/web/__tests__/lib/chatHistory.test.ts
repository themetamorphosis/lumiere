import { describe, expect, it } from "vitest";
import { MESSAGES_MAX, MESSAGE_MAX, chatHistory } from "@/lib/chatHistory";

const turn = (i: number) => ({ role: i % 2 === 0 ? ("user" as const) : ("assistant" as const), content: `turn ${i}` });

describe("chat history sent to the assistant", () => {
  it("sends a short conversation whole, as role and content", () => {
    const sent = chatHistory([{ role: "user", content: "hi" }, { role: "assistant", content: "hello" }]);
    expect(sent).toEqual([{ role: "user", content: "hi" }, { role: "assistant", content: "hello" }]);
  });

  it("keeps a long conversation within what the API accepts, so later questions still work", () => {
    // Eleven exchanges: the API refuses more than 20 messages.
    const turns = Array.from({ length: 23 }, (_, i) => turn(i));
    const sent = chatHistory(turns);
    expect(sent.length).toBeLessThanOrEqual(MESSAGES_MAX);
    expect(sent.at(-1)).toEqual(turn(22));
    expect(sent[0].role).toBe("user");
  });

  it("starts with a question even when the cut falls on an answer", () => {
    // 22 turns, user first: the last 20 begin with an answer, which is dropped.
    const sent = chatHistory(Array.from({ length: 22 }, (_, i) => turn(i)));
    expect(sent[0]).toEqual(turn(2));
    expect(sent).toHaveLength(MESSAGES_MAX);
    const odd = chatHistory(Array.from({ length: 21 }, (_, i) => turn(i)));
    expect(odd[0]).toEqual(turn(2));
    expect(odd).toHaveLength(19);
  });

  it("leaves out turns with nothing to say, such as an answer still being written", () => {
    const sent = chatHistory([
      { role: "user", content: "hi" },
      { role: "assistant", content: "  " },
      { role: "user", content: "again" },
    ]);
    expect(sent).toEqual([{ role: "user", content: "hi" }, { role: "user", content: "again" }]);
  });

  it("sends nothing when no question is left to start from", () => {
    expect(chatHistory([{ role: "assistant", content: "hello" }])).toEqual([]);
    expect(chatHistory([])).toEqual([]);
  });

  it("cuts each turn to the longest the API takes, counting characters rather than bytes", () => {
    const long = "é".repeat(MESSAGE_MAX + 50);
    expect(chatHistory([{ role: "user", content: long }])[0].content).toBe("é".repeat(MESSAGE_MAX));
    const emoji = "😀".repeat(MESSAGE_MAX + 1);
    expect(Array.from(chatHistory([{ role: "user", content: emoji }])[0].content)).toHaveLength(MESSAGE_MAX);
  });
});
