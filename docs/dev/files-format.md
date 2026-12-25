# JSON-files Store format

The files Store (`zico.store.type: files`) keeps Spans in JSON Lines segments under `zico.store.files.dir`.
This document is the format, version 1. The CLI reads the same files.

## Segments

- Name: `spans-<yyyyMMdd-HHmmss>-<seq>.jsonl`, or `.jsonl.gz` when written with `compress: gzip`.
  - The timestamp is the segment's creation time in UTC.
  - `seq` has at least 6 digits, zero-padded; each new segment takes one more than the highest in the directory.
    Numbers can have gaps: the number of a segment deleted because its first Spans could not be written is not used
    again while zico runs.
  - Segments are ordered by `seq`. Files whose name does not match are ignored.
  - Compression is decided by the extension, so a directory may mix plain and gzip segments.
- One Span per line, UTF-8, compact JSON, `\n` after every line. Lines are in arrival order; the newest Span is the
  last line of the segment with the highest `seq`.
- The Spans of one trace are written together and then flushed. A gzip segment is written with sync flushes, so it is
  readable before its trailer is written.
- After a failed write the segment is closed and cut back to its length before the trace, so none of the trace's Spans
  stays in it (a gzip segment may then lack its trailer). A segment that held no Span before, or whose gzip header
  cannot be written, is deleted.
- A new segment starts after a restart, after a rotation, after a failed write, or when the uncompressed bytes of the
  current one reach `segment-size`.
- Retention deletes whole segments, oldest first: beyond `max-size` (on-disk bytes of all segments) and, when
  `max-age` is set, those last modified before now − `max-age`. The segment being written is never deleted.

## Reading

- A line with `v` other than `1`, or that cannot be parsed, is skipped (one WARN per segment).
- An incomplete last line (a write in progress or a crash) and a gzip segment without its trailer end the segment
  quietly.
- `ts` is informative only; readers use `tsMillis`.

## Line

Keys appear in this order.

| Key | Type | Meaning |
|---|---|---|
| `v` | integer | Schema version, always `1`. |
| `traceId` | string | Trace ID, lowercase hex. |
| `spanId` | string | Span ID, 16 lowercase hex digits (unsigned 64-bit). |
| `parentId` | string or `null` | Parent Span ID, 16 lowercase hex digits; `null` for a Root Span. |
| `ts` | string | Start time, UTC, `yyyy-MM-dd'T'HH:mm:ss.SSS'Z'` (always 3 digits of milliseconds). |
| `tsMillis` | integer | Start time, epoch milliseconds. |
| `durationNs` | integer | Duration of the Span's root Method Call, nanoseconds. |
| `calls` | integer | Method Calls the agent counted under the root (including those not recorded). |
| `recs` | integer | Method Calls recorded in the Call Tree. |
| `errors` | integer | Recorded Method Calls holding an exception. |
| `error` | boolean | The root Method Call is in error. |
| `type` | string or `null` | Trace Type. |
| `class` | string or `null` | Class of the root Method Call. |
| `method` | string or `null` | Method of the root Method Call. |
| `attrs` | object | Attributes of the Span, string to string, in the order sent; `{}` when none. |
| `exception` | Exception or `null` | The root's own exception, else the first one in the Span. |
| `tree` | Method Call | The Call Tree: the root Method Call with its descendants. |

Method Stats are not stored; they are computed from `tree`.

### Exception

| Key | Type | Meaning |
|---|---|---|
| `class` | string or `null` | Exception class name. |
| `message` | string or `null` | Message. |
| `stack` | array of strings | Frames, innermost first, each `"class.method (file:line)"`. |
| `cause` | Exception or `null` | The cause, same shape. |

### Method Call (node of `tree`)

| Key | Type | Meaning |
|---|---|---|
| `method` | string | `"<class>.<method>()"`. |
| `durationNs` | integer | Duration, nanoseconds. |
| `offsetNs` | integer | Start minus the start of the root Method Call, nanoseconds. |
| `error` | boolean | `true` when this Method Call is in error; omitted when `false`. |
| `attrs` | object | Attributes, string to string; omitted when empty. |
| `exception` | Exception | The first exception this Method Call holds; omitted when none. |
| `children` | array of Method Calls | Nested Method Calls in call order; omitted when empty. |

## Example

```json
{"v":1,"traceId":"8d1b6fc39a0e4c2b9f17a5d0e3b64c21","spanId":"5b2e9a7c1d3f4e60","parentId":null,"ts":"2026-01-01T10:15:00.000Z","tsMillis":1767262500000,"durationNs":1250000000,"calls":3,"recs":3,"errors":1,"error":true,"type":"http","class":"com.example.orders.OrderController","method":"placeOrder","attrs":{"component":"http","local.service":"frontend","http.request.method":"POST","url.path":"/orders"},"exception":{"class":"java.lang.IllegalStateException","message":"out of stock","stack":["com.example.orders.OrderService.reserve (OrderService.java:88)","com.example.orders.OrderController.placeOrder (OrderController.java:41)"],"cause":null},"tree":{"method":"com.example.orders.OrderController.placeOrder()","durationNs":1250000000,"offsetNs":0,"error":true,"attrs":{"component":"http","local.service":"frontend","http.request.method":"POST","url.path":"/orders"},"exception":{"class":"java.lang.IllegalStateException","message":"out of stock","stack":["com.example.orders.OrderService.reserve (OrderService.java:88)","com.example.orders.OrderController.placeOrder (OrderController.java:41)"],"cause":null},"children":[{"method":"com.example.orders.OrderService.load()","durationNs":200000000,"offsetNs":1000000},{"method":"com.example.orders.OrderService.reserve()","durationNs":900000000,"offsetNs":250000000}]}}
```
