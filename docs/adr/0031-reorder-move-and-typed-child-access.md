# 0031 — Reorder primitive `move` and typed child access

- Status: Accepted (2026-12-09)
- Deciders: ParsleyJ

## Context

Demos need to edit a document the way an editor does: move a node under another
container, bring it to the front, step it up or down. The edit API had `set`,
`get`, `append`, `remove` and `replace`, so reordering meant a remove followed by
an append, which mints a new `NodeId` and loses identity. Callers also needed
to read children of a node without writing a sealed `when` at every site.

## Decision

1. `SvgDocument.move(nodeId, parentId, index)` reparents or reorders a node and
   keeps its `NodeId`. It is built as `removeInternal` followed by an insert into
   the new parent, so the node's subtree is reused by reference and ancestors of
   both slots are rebuilt. `index` counts after the node leaves its old slot, so
   it ranges over `0..size` of the new parent's children.
2. `bringToFront`, `sendToBack`, `raise` and `lower` are wrappers over `move`.
   At a sibling edge they return the same document instance, so repeated calls
   are idempotent.
3. Read access is `SvgNode.childNodes` (empty for leaves), `SvgDocument.parentOf`
   (`null` for root and unknown ids) and `SvgDocument.indexInParent`. The first
   delegates to the exhaustive container narrowing; the other two read the
   internal parent and child-index maps.

Move is rejected for the root, unknown ids, non-container targets, and targets at
or beneath the moved node.

## Consequences

- Public surface grows by five functions in `SvgReorder.kt`, plus `parentOf`,
  `indexInParent` in `SvgEdits.kt` and `childNodes` in `SvgNode.kt`.
- `move` re-indexes the whole document through `fromRoot`, as `append` and
  `remove` already do. It is O(n) in the document size, not O(depth), and this is
  accepted until a demo needs better.

## Amendment — 2026-12-24

The decisions above are kept as written, with one more rejected case: a move that
would put a node beneath itself. That is possible beyond "at or beneath the moved
node" when the document holds a node twice, once in the moved subtree and once as
the target. `append` and `replace` reject the same case. The parent entries would form a circle,
so that a lookup by `NodeId` would never reach the root.
