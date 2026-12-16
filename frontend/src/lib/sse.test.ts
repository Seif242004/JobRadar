import { describe, expect, it } from 'vitest';
import { readSse, SseParser, type SseEvent } from './sse';

function parseAll(chunks: string[]): SseEvent[] {
  const parser = new SseParser();
  return [...chunks.flatMap((c) => parser.push(c)), ...parser.end()];
}

describe('SseParser', () => {
  it('parses typed events with JSON data', () => {
    const events = parseAll(['event: token\ndata: {"text":"Hi"}\n\n', 'event: done\ndata: {}\n\n']);
    expect(events).toEqual([
      { event: 'token', data: '{"text":"Hi"}' },
      { event: 'done', data: '{}' },
    ]);
  });

  it('defaults the event type to "message"', () => {
    expect(parseAll(['data: plain\n\n'])).toEqual([{ event: 'message', data: 'plain' }]);
  });

  it('accepts CRLF, LF and CR line endings', () => {
    const events = parseAll([
      'event: a\r\ndata: 1\r\n\r\n',
      'event: b\rdata: 2\r\r',
      'event: c\ndata: 3\n\n',
    ]);
    expect(events.map((e) => [e.event, e.data])).toEqual([
      ['a', '1'],
      ['b', '2'],
      ['c', '3'],
    ]);
  });

  it('handles a CRLF split across two chunks', () => {
    const events = parseAll(['event: a\r', '\ndata: 1\r', '\n\r', '\n']);
    expect(events).toEqual([{ event: 'a', data: '1' }]);
  });

  it('reassembles events split at arbitrary points', () => {
    const frame = 'event: tool_call\ndata: {"id":"call-1","name":"search_postings"}\n\n';
    const chunks = frame.match(/.{1,3}/gs) ?? [];
    expect(parseAll(chunks)).toEqual([
      { event: 'tool_call', data: '{"id":"call-1","name":"search_postings"}' },
    ]);
  });

  it('joins multi-line data with newlines', () => {
    expect(parseAll(['data: line one\ndata: line two\ndata:\n\n'])).toEqual([
      { event: 'message', data: 'line one\nline two\n' },
    ]);
  });

  it('ignores comments and keep-alives, and strips one leading space only', () => {
    expect(parseAll([': keep-alive\n\n', 'data:  two spaces\n\n'])).toEqual([
      { event: 'message', data: ' two spaces' },
    ]);
  });

  it('tracks id and retry fields', () => {
    const [event] = parseAll(['id: 42\nretry: 5000\ndata: x\n\n']);
    expect(event).toMatchObject({ data: 'x', id: '42', retry: 5000 });
  });

  it('does not dispatch an event with no data', () => {
    expect(parseAll(['event: ping\n\n'])).toEqual([]);
  });

  it('discards an unterminated event at end of stream', () => {
    expect(parseAll(['data: complete\n\n', 'data: half'])).toEqual([{ event: 'message', data: 'complete' }]);
  });
});

describe('readSse', () => {
  it('decodes a byte stream, including multi-byte characters split across chunks', async () => {
    const bytes = new TextEncoder().encode('event: token\ndata: {"text":"القاهرة"}\n\n');
    const stream = new ReadableStream<Uint8Array>({
      start(controller) {
        controller.enqueue(bytes.slice(0, 25));
        controller.enqueue(bytes.slice(25));
        controller.close();
      },
    });
    const events: SseEvent[] = [];
    for await (const e of readSse(stream)) events.push(e);
    expect(events).toEqual([{ event: 'token', data: '{"text":"القاهرة"}' }]);
  });
});
