/** The most messages, and the most characters in each, that the API's assistant takes in one question. */
export const MESSAGES_MAX = 20;
export const MESSAGE_MAX = 4000;

interface Turn {
  role: "user" | "assistant";
  content: string;
}

/**
 * What to send with the next question: the conversation so far, trimmed to what the API accepts.
 * The API holds no history and refuses more than 20 messages, so the latest 20 are sent (each cut
 * to 4000 characters), starting with a question. Turns with nothing in them are left out.
 */
export function chatHistory(turns: Turn[]): { role: Turn["role"]; content: string }[] {
  const sent = turns
    .filter((t) => t.content.trim() !== "")
    .map((t) => ({ role: t.role, content: Array.from(t.content).slice(0, MESSAGE_MAX).join("") }))
    .slice(-MESSAGES_MAX);
  const firstQuestion = sent.findIndex((t) => t.role === "user");
  return firstQuestion < 0 ? [] : sent.slice(firstQuestion);
}
