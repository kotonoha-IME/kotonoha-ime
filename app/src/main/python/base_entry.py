"""On-device Direct Q4 model entry for kana-kanji candidate scoring.

Model assets and runtime configuration are pinned by the application asset policy.
Candidate processing retains the existing bounded reuse tree and cache controls.
Input segments use UTF-16 boundaries, cancellation checkpoints and explicit close().

Thread settings are selected by the registered runtime configuration.
ONNX Runtime spinning remains disabled.

"""
from collections import Counter, OrderedDict
from functools import lru_cache
import json
import marshal
import math
import mmap
import os
import struct
import sys
import zlib
from pathlib import Path
from types import SimpleNamespace


class InstrumentedTreeReuse:
    """Exact 512-node / 2,048-edge incremental causal tree evaluator with telemetry."""

    def __init__(self):
        self.previous = {}
        self.edges = OrderedDict()
        self.stats = Counter()
        self.max_order_nodes = 0
        self.max_edges_size = 0

    def evaluate(self, model, ids, parents, depths, pairs, limit, allow_retain=True):
        import numpy as np
        from phases import infer

        session = model.session
        bridge = session.bridge
        bridge.checkpoint()
        stats = self.stats
        stats["plans"] += 1
        paths = []
        for tok, parent in zip(ids, parents):
            paths.append((paths[parent] if parent >= 0 else ()) + (tok,))
        keys = [(paths[node], target) for node, target in pairs]
        misses = {}
        for key, pair in zip(keys, pairs):
            if key in self.edges:
                self.edges.move_to_end(key)
            else:
                misses.setdefault(key, pair)
        stats["requested_edges"] += len(keys)
        stats["cached_edges"] += sum(key in self.edges for key in keys)
        if not misses:
            stats["all_hit"] += 1
            return np.asarray([self.edges[key] for key in keys], dtype=np.float32)

        needed = set()
        for node, _ in misses.values():
            while node >= 0 and node not in needed:
                needed.add(node)
                node = parents[node]
        kept, fresh = [], []
        for node in sorted(needed):
            (kept if paths[node] in self.previous else fresh).append(node)
        if not fresh:
            fresh.append(kept.pop())
        order = kept + fresh
        if len(order) > self.max_order_nodes:
            self.max_order_nodes = len(order)

        local = {node: i for i, node in enumerate(order)}
        mask = np.full((len(fresh), len(order)), -10000.0, dtype="<f4")
        for i, node in enumerate(fresh):
            while node >= 0:
                mask[i, local[node]] = 0.0
                node = parents[node]
        pts = sorted({node for node, _ in misses.values()})
        pi = {node: i for i, node in enumerate(pts)}
        i64 = lambda values: np.asarray(values, dtype="<i8").tobytes()
        feed = (
            model.embeddings([ids[j] for j in fresh]).astype("<f4", copy=False).tobytes(),
            i64([min(depths[j], limit - 1) for j in fresh]),
            mask.tobytes(),
            i64([local[j] for j in pts]),
            i64([(pi[j], t) for j, t in misses.values()]),
            i64([self.previous[paths[j]] for j in kept]),
        )
        over_512 = len(order) > 512
        if over_512:
            stats["over_512_events"] += 1
        retain = allow_retain and (not over_512)
        if allow_retain and not retain:
            stats["retain_false_512_exceeded"] += 1
        next_map = {paths[j]: i for i, j in enumerate(order)} if retain else {}
        stats["runs_started"] += 1
        try:
            buf = infer(bridge, session.path, feed, retain)
            values = np.frombuffer(bytes(buf), dtype="<f4")
            if len(values) != len(misses):
                raise ValueError("Incomplete tree output")
            produced = dict(zip(misses, values))
            out = np.asarray(
                [produced[k] if k in produced else self.edges[k] for k in keys],
                dtype=np.float32,
            )
            if allow_retain:
                bridge.publish(session.path)
                self.previous = next_map
            else:
                stats["non_retaining_aux_runs"] += 1
        except BaseException:
            stats["runs_failed_or_cancelled"] += 1
            raise
        self.edges.update(produced)
        evicted = 0
        while len(self.edges) > 2048:
            self.edges.popitem(last=False)
            evicted += 1
        if evicted:
            stats["edges_evicted"] += evicted
        if len(self.edges) > self.max_edges_size:
            self.max_edges_size = len(self.edges)
        stats["runs_completed"] += 1
        stats["computed_nodes"] += len(fresh)
        stats["reused_nodes"] += len(kept)
        stats["original_nodes"] += len(ids)
        stats["computed_edges"] += len(misses)
        return out

    def evaluate_non_retaining_blank(self, model, ids, parents, depths, pairs, limit):
        """Evaluate blank-context misses without touching or overwriting the 512-node KV bank."""
        import numpy as np
        from phases import infer

        session = model.session
        bridge = session.bridge
        bridge.checkpoint()
        stats = self.stats
        stats["blank_aux_plans"] += 1
        paths = []
        for tok, parent in zip(ids, parents):
            paths.append((paths[parent] if parent >= 0 else ()) + (tok,))
        keys = [(paths[node], target) for node, target in pairs]
        misses = {}
        for key, pair in zip(keys, pairs):
            if key in self.edges:
                self.edges.move_to_end(key)
            else:
                misses.setdefault(key, pair)
        stats["requested_edges"] += len(keys)
        stats["cached_edges"] += sum(key in self.edges for key in keys)
        if not misses:
            stats["all_hit"] += 1
            return np.asarray([self.edges[key] for key in keys], dtype=np.float32)

        needed = set()
        for node, _ in misses.values():
            while node >= 0 and node not in needed:
                needed.add(node)
                node = parents[node]
        fresh = sorted(needed)
        order = fresh
        if len(order) > self.max_order_nodes:
            self.max_order_nodes = len(order)
        local = {node: i for i, node in enumerate(order)}
        mask = np.full((len(fresh), len(order)), -10000.0, dtype="<f4")
        for i, node in enumerate(fresh):
            while node >= 0:
                mask[i, local[node]] = 0.0
                node = parents[node]
        pts = sorted({node for node, _ in misses.values()})
        pi = {node: i for i, node in enumerate(pts)}
        i64 = lambda values: np.asarray(values, dtype="<i8").tobytes()
        feed = (
            model.embeddings([ids[j] for j in fresh]).astype("<f4", copy=False).tobytes(),
            i64([min(depths[j], limit - 1) for j in fresh]),
            mask.tobytes(),
            i64([local[j] for j in pts]),
            i64([(pi[j], t) for j, t in misses.values()]),
            i64([]),
        )
        stats["runs_started"] += 1
        stats["blank_aux_runs"] += 1
        try:
            buf = infer(bridge, session.path, feed, False)
            values = np.frombuffer(bytes(buf), dtype="<f4")
            if len(values) != len(misses):
                raise ValueError("Incomplete blank aux tree output")
            produced = dict(zip(misses, values))
            out = np.asarray(
                [produced[k] if k in produced else self.edges[k] for k in keys],
                dtype=np.float32,
            )
        except BaseException:
            stats["runs_failed_or_cancelled"] += 1
            raise
        self.edges.update(produced)
        evicted = 0
        while len(self.edges) > 2048:
            self.edges.popitem(last=False)
            evicted += 1
        if evicted:
            stats["edges_evicted"] += evicted
        if len(self.edges) > self.max_edges_size:
            self.max_edges_size = len(self.edges)
        stats["runs_completed"] += 1
        stats["computed_nodes"] += len(fresh)
        stats["original_nodes"] += len(ids)
        stats["computed_edges"] += len(misses)
        return out

    def snapshot(self):
        d = {k: int(v) for k, v in self.stats.items()}
        d["max_order_nodes"] = int(self.max_order_nodes)
        d["max_edges_size"] = int(self.max_edges_size)
        d["current_edges_size"] = int(len(self.edges))
        d["current_previous_nodes"] = int(len(self.previous))
        req = d.get("requested_edges", 0)
        d["edge_cache_hit_rate"] = round(d.get("cached_edges", 0) / req, 6) if req else 0.0
        tot_nodes = d.get("computed_nodes", 0) + d.get("reused_nodes", 0)
        d["node_reuse_rate"] = round(d.get("reused_nodes", 0) / tot_nodes, 6) if tot_nodes else 0.0
        return d

    def reset_stats(self):
        self.stats.clear()
        self.max_order_nodes = 0
        self.max_edges_size = len(self.edges)


class MinimalBaseDictionary:
    """Base dictionary: pure k=8, beam=32 lattice search + guaranteed literal reading."""

    def __init__(self, runtime: Path, k: int = 8, beam: int = 32, cache_entries: int = 4096, cache_candidates: int = 256):
        import numpy as np
        import marisa_trie
        import lattice

        self.search = lattice.search
        self.k = k
        self.beam = beam
        loc = runtime / "runtime/dictionary"
        self.keys = marisa_trie.Trie().mmap(str(loc / "entries.marisa"))
        self.offsets = np.load(loc / "entries.npy", mmap_mode="r")
        self.lexfile = (loc / "entries.bin").open("rb")
        self.lex = mmap.mmap(self.lexfile.fileno(), 0, access=mmap.ACCESS_READ)
        with (loc / "matrix.index").open("rb") as f, (loc / "matrix.blocks").open("rb") as data:
            magic, version, dim, group = struct.unpack(">4I", f.read(16))
            assert (magic, version) == (0x4A4D4154, 1)
            self.conn = np.empty((dim, dim), dtype="<u2")
            for start in range(0, dim, group):
                off, size, rawsize = struct.unpack(">3I", f.read(12))
                assert data.tell() == off
                raw = zlib.decompress(data.read(size))
                assert len(raw) == rawsize
                self.conn[start : start + group] = np.frombuffer(raw, dtype="<u2").reshape(-1, dim)
        self.entries = lru_cache(cache_entries)(self._entries)
        self.candidates = lru_cache(cache_candidates)(self._candidates)

    def _entries(self, sub: str):
        i = self.keys.get(sub)
        if i is None:
            return ()
        a, n = map(int, self.offsets[i])
        return marshal.loads(self.lex[a : a + n])

    def _candidates(self, y: str):
        from graph_bridge import check

        if not y:
            return {"words": [], "costs": [], "prior": [], "paths": [], "edges": []}
        edges = []
        for a, ch in enumerate(y):
            check()
            for b in range(a + 1, min(len(y), a + 14) + 1):
                edges.extend([a, b, *v] for v in self.entries(y[a:b]))
            edges.append([a, a + 1, ch, 0, 0, 20000])
        result = self.search(y, edges, self.conn, k=self.k, beam=self.beam)
        words = [w for w, _, _ in result]
        costs = [float(c) for _, c, _ in result]
        paths = [p for _, _, p in result]
        if y not in words:
            lit = self.search(y, edges, self.conn, k=1, beam=self.beam, target=y)
            assert lit and lit[0][0] == y
            words.append(lit[0][0])
            costs.append(float(lit[0][1]))
            paths.append(lit[0][2])
        c0 = min(costs)
        prior = [round(c0 - c, 5) for c in costs]
        return {"words": words, "costs": costs, "prior": prior, "paths": paths, "edges": edges}

    def close(self):
        self.candidates.cache_clear()
        self.entries.cache_clear()
        self.lex.close()
        self.lexfile.close()


def _extract_segments_fast(reading: str, slate: dict, allowed_words: list, bridge) -> dict:
    """Opt D: BMP fast-path UTF-16 segment extraction."""
    bridge.checkpoint()
    edges = slate.get("edges")
    paths = slate.get("paths")
    native_words = slate.get("words")
    if not reading or not edges or not paths or len(paths) != len(native_words):
        return {}
    bmp_only = reading.isascii() or (max(map(ord, reading)) <= 0xFFFF)
    if not bmp_only:
        utf16 = [0]
        for ch in reading:
            utf16.append(utf16[-1] + (2 if ord(ch) > 0xFFFF else 1))
    allowed = set(allowed_words)
    metadata = {}
    rlen = len(reading)
    for word, path in zip(native_words, paths):
        bridge.checkpoint()
        if word not in allowed or not word or not path or len(path) > rlen:
            continue
        next_start = 0
        surface = []
        parts = []
        ok = True
        for idx in path:
            if type(idx) is not int or not (0 <= idx < len(edges)):
                ok = False
                break
            start, end, text = edges[idx][:3]
            if not (type(start) is int and type(end) is int and start == next_start and start < end <= rlen and text):
                ok = False
                break
            surface.append(text)
            if bmp_only:
                parts.append([start, end, text])
            else:
                parts.append([utf16[start], utf16[end], text])
            next_start = end
        if ok and next_start == rlen and "".join(surface) == word:
            metadata[word] = parts
    return metadata


class StandardEngine:
    """Compatibility wrapper for the Standard profile."""

    def __init__(self, root, bridge, intra_threads: int = 2):
        from mobile_entry import LiveEngine

        self.profile = "Standard"
        self.intra_threads = int(intra_threads)
        self.bridge = bridge
        self.inner = LiveEngine(root, bridge)
        self.q4_reuse = InstrumentedTreeReuse()
        self.d8_reuse = InstrumentedTreeReuse()
        self.inner.ime.lm.reuse = self.q4_reuse
        self.inner.ime.core.d.d.reuse = self.d8_reuse

    def convert(self, ctx, reading, detail=False, timing=False):
        if not reading:
            self.bridge.checkpoint()
            return json.dumps({"words": [], "choice": 0, "called": False}, ensure_ascii=False, separators=(",", ":"))
        return self.inner.convert(ctx, reading, detail, timing)

    def reset_telemetry(self):
        self.q4_reuse.reset_stats()
        self.d8_reuse.reset_stats()

    def telemetry(self):
        snap = self.q4_reuse.snapshot()
        snap["profile"] = self.profile
        snap["intra_threads"] = self.intra_threads
        snap["allow_spinning"] = False
        snap["cond_split_triggered"] = 0
        snap["blank_aux_runs"] = 0
        snap["blank_hits"] = 0
        snap["blank_misses"] = 0
        snap["blank_lru_evicted"] = 0
        snap["blank_cache_size"] = 0
        snap["d8_reuse"] = self.d8_reuse.snapshot()
        return json.dumps(snap, ensure_ascii=False, separators=(",", ":"))

    def close(self):
        self.q4_reuse.previous.clear()
        self.q4_reuse.edges.clear()
        self.d8_reuse.previous.clear()
        self.d8_reuse.edges.clear()
        self.inner.close()


class Minimal24MEngine:
    """Direct Q4 E1_opt / E3p_opt with configurable intra_threads (2 or 4) and allow_spinning=False."""

    def __init__(self, profile: str, root, bridge, intra_threads: int = 2):
        if profile not in ("E1_opt", "E3p_opt"):
            raise ValueError(f"Unsupported minimal profile: {profile}")
        for key in ("OPENBLAS_NUM_THREADS", "MKL_NUM_THREADS", "OMP_NUM_THREADS"):
            os.environ[key] = "1"
        self.profile = profile
        self.is_e3p = profile == "E3p_opt"
        self.intra_threads = int(intra_threads)
        self.root = Path(root).resolve(strict=True)
        self.bridge = bridge

        extra_paths = [
            str(self.root),
            str(self.root / "runtime/engine"),
            str(self.root / "runtime/model"),
            str(self.root / "runtime/lattice"),
        ]
        for p in reversed(extra_paths):
            if p not in sys.path:
                sys.path.insert(0, p)

        from graph_bridge import request
        request.bridge = self.bridge

        import numpy as np
        import native_ort
        import native_features
        from vocab_codec import encoder
        from token_tree import TokenTree

        self.np = np
        self.TokenTree = TokenTree
        self.native_features = native_features

        native_dir = self.root / "runtime/model"
        selected = json.loads((native_dir / "runtime.json").read_bytes())
        n50_cfg = json.loads((native_dir / selected["config"]).read_bytes())["configs"][selected["readout"]]
        self.std = np.asarray(n50_cfg["std"], dtype=np.float64)
        self.beta = np.asarray(n50_cfg["beta"], dtype=np.float64)
        self.scale = float(n50_cfg["scale"])

        folder = native_dir / selected["model_dir"]
        cfg = json.loads((folder / "model.json").read_bytes())
        lm = native_ort.NativeORT.__new__(native_ort.NativeORT)
        lm.bits = cfg.get("input_bits", cfg["bits"])
        lm.block = cfg["block"]
        lm.limit = cfg["config"]["length"]
        onnx_path = str(folder / "incremental.onnx")
        lm.session = SimpleNamespace(path=onnx_path, bridge=self.bridge)
        open_cfg = getattr(self.bridge, "openModelConfigured", None)
        if open_cfg is not None:
            # Strictly enforce allow_spinning=False and Direct Q4
            open_cfg(onnx_path, self.intra_threads, False, "")
        else:
            self.bridge.openModel(onnx_path)

        def _array(k, dtype):
            d = cfg.get("input_vocab", cfg["vocab"])[k]
            return np.memmap(folder / d["file"], mode="r", dtype=dtype, offset=d["offset"], shape=tuple(d["shape"]))

        lm.table = _array("word.q", np.uint8)
        lm.scale = _array("word.s", "<f4").reshape(lm.table.shape[:2])
        lm.toids = encoder(json.loads((native_dir / "vocab.json").read_bytes()))
        lm.blank = {}
        self.lm = lm

        self.reuse = InstrumentedTreeReuse()
        self.blank_cache = OrderedDict()
        self.blank_lru_cap = 4096
        self.blank_stats = Counter()
        self.dic = MinimalBaseDictionary(self.root, k=8, beam=32, cache_entries=4096, cache_candidates=256)

    def _blank_get(self, w: str):
        if w in self.blank_cache:
            self.blank_cache.move_to_end(w)
            self.blank_stats["blank_hits"] += 1
            return self.blank_cache[w]
        self.blank_stats["blank_misses"] += 1
        return None

    def _blank_put_many(self, words, vecs):
        for w, v in zip(words, vecs, strict=True):
            self.blank_cache[w] = v
            self.blank_cache.move_to_end(w)
        evicted = 0
        while len(self.blank_cache) > self.blank_lru_cap:
            self.blank_cache.popitem(last=False)
            evicted += 1
        if evicted:
            self.blank_stats["blank_lru_evicted"] += evicted

    def _estimate_needed_order_nodes(self, tree) -> int:
        pairs = [pair for group in tree.outputs for line in group for pair in line]
        if not pairs:
            return 0
        paths = []
        for tok, parent in zip(tree.tokens, tree.parent):
            paths.append((paths[parent] if parent >= 0 else ()) + (tok,))
        edges_cache = self.reuse.edges
        needed = set()
        for node, target in pairs:
            if (paths[node], target) in edges_cache:
                continue
            cur = node
            while cur >= 0 and cur not in needed:
                needed.add(cur)
                cur = tree.parent[cur]
        return len(needed)

    def _eval_groups(self, groups, non_retaining_blank=False):
        tree = self.TokenTree()
        for g in groups:
            tree.add(g)
        pairs = [pair for group in tree.outputs for line in group for pair in line]
        if pairs:
            if non_retaining_blank:
                values = self.reuse.evaluate_non_retaining_blank(
                    self.lm, tree.tokens, tree.parent, tree.depth, pairs, self.lm.limit
                )
            else:
                values = self.reuse.evaluate(
                    self.lm, tree.tokens, tree.parent, tree.depth, pairs, self.lm.limit, allow_retain=True
                )
        else:
            values = self.np.zeros(0, dtype=self.np.float32)
        offset = 0
        result = []
        for group in tree.outputs:
            rows = []
            for line in group:
                rows.append(values[offset : offset + len(line)].astype(self.np.float64))
                offset += len(line)
            result.append(rows)
        assert offset == len(values)
        return result

    def _plain_24m_scores(self, ctx: str, words: list):
        if not ctx:
            misses = []
            seen = set()
            for w in words:
                if self._blank_get(w) is None and w not in seen:
                    seen.add(w)
                    misses.append(w)
            if misses:
                res = self._eval_groups([self.lm.group("", misses)], non_retaining_blank=False)
                self._blank_put_many(misses, self.lm.stacked(res[0]))
            out = []
            for w in words:
                bv = self.blank_cache[w]
                out.append((float(bv[0]) + float(bv[4])) / math.sqrt(len(w) + 1))
            return out

        group = self.lm.group(ctx, words)
        rows = self._eval_groups([group], non_retaining_blank=False)[0]
        return [float(vals.sum()) / math.sqrt(len(w) + 1) for vals, w in zip(rows[1:], words, strict=True)]

    def _native50_scores(self, ctx: str, words: list):
        np = self.np
        misses = []
        seen_miss = set()
        for w in words:
            if self._blank_get(w) is None and w not in seen_miss:
                seen_miss.add(w)
                misses.append(w)

        do_split = False
        if ctx and misses:
            probe_tree = self.TokenTree()
            probe_tree.add(self.lm.group(ctx, words))
            probe_tree.add(self.lm.group("", misses))
            if self._estimate_needed_order_nodes(probe_tree) > 512:
                do_split = True
                self.blank_stats["cond_split_triggered"] += 1

        if do_split:
            ctx_res = self._eval_groups([self.lm.group(ctx, words)], non_retaining_blank=False)
            s = self.lm.stacked(ctx_res[0])
            b_res = self._eval_groups([self.lm.group("", misses)], non_retaining_blank=True)
            self._blank_put_many(misses, self.lm.stacked(b_res[0]))
            b = np.array([self.blank_cache[w] for w in words])
        else:
            groups = ([self.lm.group(ctx, words)] if ctx else []) + ([self.lm.group("", misses)] if misses else [])
            res = self._eval_groups(groups, non_retaining_blank=False) if groups else []
            if misses:
                self._blank_put_many(misses, self.lm.stacked(res[-1]))
            b = np.array([self.blank_cache[w] for w in words])
            s = self.lm.stacked(res[0]) if ctx else b

        x = self.native_features.features(s, b, words)
        x = x - x.mean(0)
        q = self.scale * (np.clip(x / self.std, -7.0, 7.0) @ self.beta)
        return q.tolist()

    def convert(self, ctx, reading, detail=False, timing=False):
        from graph_bridge import request

        request.bridge = self.bridge
        self.bridge.checkpoint()
        ctx = (ctx or "")[-64:]
        reading = reading or ""
        if not reading:
            return json.dumps({"words": [], "choice": 0, "called": False}, ensure_ascii=False, separators=(",", ":"))

        slate = self.dic.candidates(reading)
        ws = slate["words"]
        prior = slate["prior"]

        if len(ws) <= 1:
            choice = 0
            called = False
        else:
            called = True
            if self.is_e3p and ctx:
                q = self._native50_scores(ctx, ws)
                scores = [qv + 1.00 * pv for qv, pv in zip(q, prior)]
            else:
                raw_s = self._plain_24m_scores(ctx, ws)
                scores = [s + 0.50 * p for s, p in zip(raw_s, prior)]
            choice = max(range(len(ws)), key=lambda i: (scores[i], -i))

        out = {"words": ws, "choice": int(choice), "called": bool(called)}
        segments = _extract_segments_fast(reading, slate, ws, self.bridge)
        if segments:
            out["segments"] = segments
        self.bridge.checkpoint()
        return json.dumps(out, ensure_ascii=False, separators=(",", ":"))

    def reset_telemetry(self):
        self.reuse.reset_stats()
        self.blank_stats.clear()

    def telemetry(self):
        snap = self.reuse.snapshot()
        snap["profile"] = self.profile
        snap["intra_threads"] = self.intra_threads
        snap["allow_spinning"] = False
        snap["blank_cache_size"] = len(self.blank_cache)
        ci = self.dic.entries.cache_info()
        snap["entries_hits"] = ci.hits
        snap["entries_misses"] = ci.misses
        for k in ("cond_split_triggered", "blank_hits", "blank_misses", "blank_lru_evicted"):
            snap[k] = int(self.blank_stats.get(k, 0))
        return json.dumps(snap, ensure_ascii=False, separators=(",", ":"))

    def close(self):
        self.blank_cache.clear()
        self.reuse.previous.clear()
        self.reuse.edges.clear()
        self.dic.close()


def create_engine(profile, root, bridge, intra_threads=2):
    if profile == "Standard":
        return StandardEngine(root, bridge, intra_threads=int(intra_threads))
    return Minimal24MEngine(profile, root, bridge, intra_threads=int(intra_threads))
