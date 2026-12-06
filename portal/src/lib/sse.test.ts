import { describe, expect, it } from "vitest";
import { readSse } from "./sse";

function body(...chunks: string[]): ReadableStream<Uint8Array> {
  const encoder = new TextEncoder();
  return new ReadableStream({
    start(controller) {
      for (const chunk of chunks) controller.enqueue(encoder.encode(chunk));
      controller.close();
    },
  });
}

async function all(stream: ReadableStream<Uint8Array>) {
  const out = [];
  for await (const event of readSse(stream)) out.push(event);
  return out;
}

describe("readSse", () => {
  it("reassembles events split across chunks, with CRLF, comments and multi-line data", async () => {
    const events = await all(
      body(
        "event:run\nda",
        'ta:{"a":1}\n\n',
        ": keep-alive\r\n\r\nevent: text\r\ndata: one\r\ndata: two\r\n\r\n",
        "data:last",
      ),
    );
    expect(events).toEqual([
      { event: "run", data: '{"a":1}' },
      { event: "text", data: "one\ntwo" },
      { event: "message", data: "last" },
    ]);
  });
});
