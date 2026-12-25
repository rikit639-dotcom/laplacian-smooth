/*
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 * Copyright (c) 2026 JOSM Plugin Builder
 */
package org.openstreetmap.josm.plugins.laplaciansmooth.algorithms;

import org.openstreetmap.josm.data.coor.EastNorth;
import java.util.*;
import java.util.function.BooleanSupplier;

public class LineSmoother {

    private static final class LongPairSet {
        long[] keys;
        boolean[] used;
        private int mask;
        private int size;
        private int resizeThreshold;

        LongPairSet(int initialCapacity) {
            int cap = 16;
            while (cap < initialCapacity * 2) cap <<= 1;
            keys = new long[cap];
            used = new boolean[cap];
            mask = cap - 1;
            resizeThreshold = (cap * 2) / 3;
        }

        void add(long key) {
            if (size >= resizeThreshold) rehash();
            int idx = mix(key) & mask;
            while (used[idx]) {
                if (keys[idx] == key) return;
                idx = (idx + 1) & mask;
            }
            used[idx] = true;
            keys[idx] = key;
            size++;
        }

        boolean contains(long key) {
            if (size == 0) return false;
            int idx = mix(key) & mask;
            while (used[idx]) {
                if (keys[idx] == key) return true;
                idx = (idx + 1) & mask;
            }
            return false;
        }

        int size() {
            return size;
        }

        private void rehash() {
            long[] oldKeys = keys;
            boolean[] oldUsed = used;
            int newCap = oldKeys.length << 1;
            keys = new long[newCap];
            used = new boolean[newCap];
            mask = newCap - 1;
            resizeThreshold = (newCap * 2) / 3;
            size = 0;
            for (int i = 0; i < oldKeys.length; i++) {
                if (oldUsed[i]) add(oldKeys[i]);
            }
        }

        private static int mix(long z) {
            z ^= (z >>> 33);
            z *= 0xff51afd7ed558ccdL;
            z ^= (z >>> 33);
            return (int) z;
        }
    }

    private static final class SegmentGrid {
        private int[] head = new int[0];
        private int[] touchedCells = new int[0];
        private int touchedCount = 0;
        private int[] nodeSeg = new int[0];
        private int[] nodeNext = new int[0];
        private int nodeCount = 0;
        private int[] seenStamp = new int[0];
        private int stamp = 1;
        private int[] oversized = new int[16];
        private int oversizedCount = 0;
        private int[] cellBuf = new int[256];

        private void ensureGrid(int gridSize, int segCount) {
            int totalCells = gridSize * gridSize;
            if (head.length < totalCells) {
                head = new int[totalCells];
                Arrays.fill(head, -1);
                touchedCells = new int[totalCells];
            } else {
                for (int i = 0; i < touchedCount; i++) {
                    head[touchedCells[i]] = -1;
                }
            }
            int minNodes = Math.max(64, segCount + (segCount >> 2));
            if (nodeSeg.length < minNodes) {
                nodeSeg = new int[minNodes];
                nodeNext = new int[minNodes];
            }
            touchedCount = 0;
            nodeCount = 0;
            oversizedCount = 0;
            if (seenStamp.length < segCount) {
                seenStamp = new int[segCount];
                stamp = 1;
            }
        }

        private void addNode(int cellIdx, int seg) {
            if (head[cellIdx] == -1) {
                touchedCells[touchedCount++] = cellIdx;
            }
            if (nodeCount == nodeSeg.length) {
                int newCap = nodeSeg.length << 1;
                nodeSeg = Arrays.copyOf(nodeSeg, newCap);
                nodeNext = Arrays.copyOf(nodeNext, newCap);
            }
            nodeSeg[nodeCount] = seg;
            nodeNext[nodeCount] = head[cellIdx];
            head[cellIdx] = nodeCount++;
        }

        private void addOversized(int seg) {
            if (oversizedCount == oversized.length) {
                oversized = Arrays.copyOf(oversized, oversized.length << 1);
            }
            oversized[oversizedCount++] = seg;
        }

        LongPairSet findIntersectingPairs(
                List<EastNorth> points,
                boolean isClosed,
                boolean hasClosingDuplicate,
                double scale,
                BooleanSupplier checkCancelled) {

            int n = points.size();
            LongPairSet pairs = new LongPairSet(16);
            int segCount = hasClosingDuplicate ? (n - 1) : (isClosed ? n : (n - 1));
            if (segCount < (isClosed ? 4 : 3)) {
                return pairs;
            }

            double s = scale > 0.0 ? scale : 1.0;
            double areaEps = 1e-11 * s * s;
            double dxEps = 1e-12 * s;

            int pointLimit = hasClosingDuplicate ? (n - 1) : n;
            double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE;
            double maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
            for (int i = 0; i < pointLimit; i++) {
                EastNorth p = points.get(i);
                double x = p.east(), y = p.north();
                if (x < minX) minX = x;
                if (y < minY) minY = y;
                if (x > maxX) maxX = x;
                if (y > maxY) maxY = y;
            }

            int gridSize = Math.min(512, Math.max(2, (int) Math.sqrt(segCount)));
            double spanX = maxX - minX;
            double spanY = maxY - minY;
            double cellW = (spanX > 0.0 ? spanX : s) / gridSize + dxEps;
            double cellH = (spanY > 0.0 ? spanY : s) / gridSize + dxEps;
            int maxCellsPerSegment = Math.max(32, gridSize * 2);
            int pairCap = Math.min(100_000, Math.max(256, segCount));
            double padY = cellH * 1e-9;

            ensureGrid(gridSize, segCount);

            for (int i = 0; i < segCount; i++) {
                if ((i & 0x3FF) == 0 && checkCancelled != null && checkCancelled.getAsBoolean()) {
                    return pairs;
                }
                int iNext = segmentEndIndex(i, segCount, isClosed, hasClosingDuplicate);
                EastNorth p1 = points.get(i);
                EastNorth p2 = points.get(iNext);

                double ax = p1.east(), ay = p1.north();
                double bx = p2.east(), by = p2.north();
                if (ax > bx) {
                    double tx = ax; ax = bx; bx = tx;
                    double ty = ay; ay = by; by = ty;
                }
                double sMinY = Math.min(ay, by);
                double sMaxY = Math.max(ay, by);

                int x1 = clampCell((int) ((ax - minX) / cellW), gridSize);
                int y1 = clampCell((int) ((sMinY - minY) / cellH), gridSize);
                int x2 = clampCell((int) ((bx - minX) / cellW), gridSize);
                int y2 = clampCell((int) ((sMaxY - minY) / cellH), gridSize);

                if (x1 == x2 && y1 == y2) {
                    int cellIdx = x1 * gridSize + y1;
                    for (int curr = head[cellIdx]; curr != -1; curr = nodeNext[curr]) {
                        int o = nodeSeg[curr];
                        if (areAdjacentSegments(i, o, segCount, isClosed)) continue;
                        int oNext = segmentEndIndex(o, segCount, isClosed, hasClosingDuplicate);
                        if (segmentsIntersect(p1, p2, points.get(o), points.get(oNext), areaEps)) {
                            pairs.add(packPair(o, i));
                            if (pairs.size() >= pairCap) return pairs;
                        }
                    }
                    for (int k = 0; k < oversizedCount; k++) {
                        int o = oversized[k];
                        if (areAdjacentSegments(i, o, segCount, isClosed)) continue;
                        int oNext = segmentEndIndex(o, segCount, isClosed, hasClosingDuplicate);
                        if (segmentsIntersect(p1, p2, points.get(o), points.get(oNext), areaEps)) {
                            pairs.add(packPair(o, i));
                            if (pairs.size() >= pairCap) return pairs;
                        }
                    }
                    addNode(cellIdx, i);
                    continue;
                }

                int estCells = (x2 - x1 + 1) + (y2 - y1 + 1);
                if (estCells > maxCellsPerSegment) {
                    for (int o = 0; o < i; o++) {
                        if (areAdjacentSegments(i, o, segCount, isClosed)) continue;
                        int oNext = segmentEndIndex(o, segCount, isClosed, hasClosingDuplicate);
                        if (segmentsIntersect(p1, p2, points.get(o), points.get(oNext), areaEps)) {
                            pairs.add(packPair(o, i));
                            if (pairs.size() >= pairCap) return pairs;
                        }
                    }
                    addOversized(i);
                } else {
                    if (++stamp == Integer.MAX_VALUE) {
                        Arrays.fill(seenStamp, 0);
                        stamp = 1;
                    }
                    int bufLen = 0;
                    double dx = bx - ax;
                    double dy = by - ay;
                    for (int gx = x1; gx <= x2; gx++) {
                        int gyStart, gyEnd;
                        if (dx < dxEps) {
                            gyStart = y1;
                            gyEnd = y2;
                        } else {
                            double colLeft = minX + gx * cellW;
                            double colRight = minX + (gx + 1) * cellW;
                            double t0 = Math.max(0.0, (colLeft - ax) / dx);
                            double t1 = Math.min(1.0, (colRight - ax) / dx);
                            double yAt0 = ay + dy * t0;
                            double yAt1 = ay + dy * t1;
                            double cMinY = Math.min(yAt0, yAt1) - padY;
                            double cMaxY = Math.max(yAt0, yAt1) + padY;
                            gyStart = clampCell((int) ((cMinY - minY) / cellH), gridSize);
                            gyEnd = clampCell((int) ((cMaxY - minY) / cellH), gridSize);
                        }
                        int colOffset = gx * gridSize;
                        for (int gy = gyStart; gy <= gyEnd; gy++) {
                            int cIdx = colOffset + gy;
                            if (bufLen == cellBuf.length) {
                                cellBuf = Arrays.copyOf(cellBuf, cellBuf.length << 1);
                            }
                            cellBuf[bufLen++] = cIdx;
                            for (int curr = head[cIdx]; curr != -1; curr = nodeNext[curr]) {
                                int o = nodeSeg[curr];
                                if (seenStamp[o] == stamp) continue;
                                seenStamp[o] = stamp;
                                if (areAdjacentSegments(i, o, segCount, isClosed)) continue;
                                int oNext = segmentEndIndex(o, segCount, isClosed, hasClosingDuplicate);
                                if (segmentsIntersect(p1, p2, points.get(o), points.get(oNext), areaEps)) {
                                    pairs.add(packPair(o, i));
                                    if (pairs.size() >= pairCap) return pairs;
                                }
                            }
                        }
                    }
                    for (int k = 0; k < oversizedCount; k++) {
                        int o = oversized[k];
                        if (areAdjacentSegments(i, o, segCount, isClosed)) continue;
                        int oNext = segmentEndIndex(o, segCount, isClosed, hasClosingDuplicate);
                        if (segmentsIntersect(p1, p2, points.get(o), points.get(oNext), areaEps)) {
                            pairs.add(packPair(o, i));
                            if (pairs.size() >= pairCap) return pairs;
                        }
                    }
                    for (int b = 0; b < bufLen; b++) {
                        addNode(cellBuf[b], i);
                    }
                }
            }
            return pairs;
        }
    }

    private static int clampCell(int c, int gridSize) {
        return c < 0 ? 0 : (c >= gridSize ? gridSize - 1 : c);
    }

    private static int segmentEndIndex(int segIdx, int segCount, boolean isClosed, boolean hasClosingDuplicate) {
        return (isClosed && !hasClosingDuplicate) ? ((segIdx + 1) % segCount) : (segIdx + 1);
    }

    private static boolean areAdjacentSegments(int i, int o, int segCount, boolean isClosed) {
        if (i == o || Math.abs(i - o) <= 1) return true;
        return isClosed && segCount > 2 && ((i == 0 && o == segCount - 1) || (i == segCount - 1 && o == 0));
    }

    private static long packPair(int a, int b) {
        return (a < b) ? (((long) a << 32) | (b & 0xFFFFFFFFL)) : (((long) b << 32) | (a & 0xFFFFFFFFL));
    }

    private static int normalizePointIndex(int idx, int pointCount, boolean isClosed, boolean hasClosingDuplicate) {
        if (isClosed && hasClosingDuplicate && idx == pointCount - 1) {
            return 0;
        }
        return idx;
    }

    private static void addPairOffenders(long pair, int n, boolean isClosed, boolean hasClosingDuplicate, Set<Integer> offenders) {
        int segCount = hasClosingDuplicate ? (n - 1) : (isClosed ? n : (n - 1));
        int s1 = (int) (pair >>> 32);
        int s2 = (int) (pair & 0xFFFFFFFFL);
        offenders.add(normalizePointIndex(s1, n, isClosed, hasClosingDuplicate));
        offenders.add(normalizePointIndex(segmentEndIndex(s1, segCount, isClosed, hasClosingDuplicate), n, isClosed, hasClosingDuplicate));
        offenders.add(normalizePointIndex(s2, n, isClosed, hasClosingDuplicate));
        offenders.add(normalizePointIndex(segmentEndIndex(s2, segCount, isClosed, hasClosingDuplicate), n, isClosed, hasClosingDuplicate));
    }

    private static List<EastNorth> buildTestPoints(List<EastNorth> iterationStart, List<EastNorth> iterationEnd, double[] pointFactor, boolean[] frozen, boolean isClosed, double scale) {
        int n = iterationStart.size();
        int limit = isClosed ? n - 1 : n;
        double s = scale > 0.0 ? scale : 1.0;
        double lenEps = 1e-9 * s;
        double limitEps = 1e-11 * s;
        List<EastNorth> testPoints = new ArrayList<>(n);
        for (int i = 0; i < limit; i++) {
            EastNorth startP = iterationStart.get(i);
            EastNorth endP = iterationEnd.get(i);

            double localFactor = frozen[i] ? 0.0 : pointFactor[i];
            double dx = (endP.east() - startP.east()) * localFactor;
            double dy = (endP.north() - startP.north()) * localFactor;

            EastNorth prevP = getPrevAt(iterationStart, i, isClosed, true);
            EastNorth nextP = getNextAt(iterationStart, i, isClosed, true);
            double distPrev = Math.hypot(startP.east() - prevP.east(), startP.north() - prevP.north());
            double distNext = Math.hypot(startP.east() - nextP.east(), startP.north() - nextP.north());

            double refDist;
            if (distPrev > lenEps && distNext > lenEps) {
                refDist = 0.5 * (distPrev + distNext);
            } else if (distPrev > lenEps) {
                refDist = distPrev;
            } else if (distNext > lenEps) {
                refDist = distNext;
            } else {
                refDist = 0.0;
            }

            double safeLimit = refDist * 0.45;
            double moveDist = Math.hypot(dx, dy);

            if (safeLimit <= limitEps) {
                dx = 0.0;
                dy = 0.0;
            } else if (moveDist > safeLimit) {
                double ratio = safeLimit / moveDist;
                dx *= ratio;
                dy *= ratio;
            }
            testPoints.add(new EastNorth(startP.east() + dx, startP.north() + dy));
        }
        if (isClosed && !testPoints.isEmpty()) {
            testPoints.add(testPoints.get(0));
        }
        return testPoints;
    }

    private static List<EastNorth> smoothLaplacianInternal(
            List<EastNorth> points,
            int iterations,
            double lambda,
            boolean autoIterations,
            boolean autoLambda,
            boolean preserveEndpoints,
            boolean preserveCorners,
            double cornerAngleThreshold,
            boolean useTaubin,
            boolean isClosed,
            Set<Integer> fixedExtra,
            double eastNorthPerMeter,
            BooleanSupplier checkCancelled,
            Runnable onIterationDone) {

        if (points.size() < 3 || iterations <= 0 || lambda <= 0) {
            return new ArrayList<>(points);
        }

        double offE = points.get(0).east();
        double offN = points.get(0).north();
        List<EastNorth> current = new ArrayList<>(points.size());
        for (EastNorth p : points) {
            current.add(new EastNorth(p.east() - offE, p.north() - offN));
        }

        double effectiveCornerThreshold = preserveCorners ? cornerAngleThreshold : 0.0;
        double mu = -1.05 * lambda;
        if (lambda > 0.5) {
            double maxAbsMu = Math.max(0.0, (0.9 / (2.0 * lambda - 1.0) - 1.0) * 0.5);
            if (-mu > maxAbsMu) {
                mu = -maxAbsMu;
            }
        }
        int n = current.size();
        int limit = isClosed ? n - 1 : n;
        double scale = eastNorthPerMeter > 0.0 ? eastNorthPerMeter : 1.0;
        final double convergenceEps = 1e-4 * scale;
        SegmentGrid grid = new SegmentGrid();
        LongPairSet baselinePairs = null;

        for (int iter = 0; iter < iterations; iter++) {
            if (checkCancelled != null && checkCancelled.getAsBoolean()) {
                return null;
            }

            List<EastNorth> iterationStart = current;
            if (baselinePairs == null) {
                baselinePairs = grid.findIntersectingPairs(iterationStart, isClosed, true, scale, checkCancelled);
                if (checkCancelled != null && checkCancelled.getAsBoolean()) {
                    return null;
                }
            }

            boolean[] cornerFlags = null;
            if (preserveCorners && effectiveCornerThreshold > 0.0) {
                cornerFlags = new boolean[limit];
                for (int i = 0; i < limit; i++) {
                    cornerFlags[i] = isCornerAt(iterationStart, i, effectiveCornerThreshold, isClosed, true);
                }
            }

            List<EastNorth> step1 = applyLaplacianStep(iterationStart, lambda, autoLambda, preserveEndpoints, cornerFlags, isClosed, fixedExtra, scale);
            List<EastNorth> iterationEnd = useTaubin
                ? applyLaplacianStep(step1, mu, autoLambda, preserveEndpoints, cornerFlags, isClosed, fixedExtra, scale)
                : step1;

            double[] pointFactor = new double[n];
            Arrays.fill(pointFactor, 1.0);
            boolean[] frozen = new boolean[n];
            List<EastNorth> accepted = iterationStart;
            LongPairSet acceptedPairs = null;

            for (int attempt = 0; attempt < 6; attempt++) {
                List<EastNorth> testPoints = buildTestPoints(iterationStart, iterationEnd, pointFactor, frozen, isClosed, scale);
                LongPairSet currentPairs = grid.findIntersectingPairs(testPoints, isClosed, true, scale, checkCancelled);
                if (checkCancelled != null && checkCancelled.getAsBoolean()) {
                    return null;
                }

                Set<Integer> newOffenders = null;
                if (currentPairs.size() > 0) {
                    for (int pi = 0; pi < currentPairs.used.length; pi++) {
                        if (currentPairs.used[pi]) {
                            long pair = currentPairs.keys[pi];
                            if (!baselinePairs.contains(pair)) {
                                if (newOffenders == null) newOffenders = new HashSet<>();
                                addPairOffenders(pair, n, isClosed, true, newOffenders);
                            }
                        }
                    }
                }

                if (newOffenders == null) {
                    accepted = testPoints;
                    acceptedPairs = currentPairs;
                    break;
                }
                if (attempt < 4) {
                    for (int idx : newOffenders) {
                        pointFactor[idx] *= 0.5;
                    }
                } else if (attempt == 4) {
                    for (int idx : newOffenders) {
                        frozen[idx] = true;
                    }
                }
            }

            double maxDisp = 0.0;
            if (autoIterations) {
                for (int i = 0; i < limit; i++) {
                    EastNorth pOld = current.get(i);
                    EastNorth pNew = accepted.get(i);
                    double d = Math.hypot(pNew.east() - pOld.east(), pNew.north() - pOld.north());
                    if (d > maxDisp) maxDisp = d;
                }
            }
            boolean rolledBack = (accepted == iterationStart);
            current = accepted;
            baselinePairs = acceptedPairs;
            if (onIterationDone != null) {
                onIterationDone.run();
            }
            if (rolledBack) {
                break;
            }
            if (autoIterations && maxDisp < convergenceEps) {
                break;
            }
        }

        List<EastNorth> result = new ArrayList<>(current.size());
        for (EastNorth p : current) {
            result.add(new EastNorth(p.east() + offE, p.north() + offN));
        }
        return result;
    }

    private static List<EastNorth> applyLaplacianStep(
            List<EastNorth> pts,
            double l,
            boolean autoLambda,
            boolean pEnd,
            boolean[] cornerFlags,
            boolean closed,
            Set<Integer> fixedExtra,
            double scale) {

        int n = pts.size();
        if (n < 2) return new ArrayList<>(pts);
        List<EastNorth> next = new ArrayList<>(n);
        double lenEps = 1e-9 * (scale > 0.0 ? scale : 1.0);

        int limit = closed ? n - 1 : n;
        int sIdx = (!closed && pEnd) ? 1 : 0;
        int eIdx = (!closed && pEnd) ? n - 1 : limit;

        for (int i = 0; i < limit; i++) {
            if (i < sIdx || i >= eIdx || (cornerFlags != null && cornerFlags[i]) || (fixedExtra != null && fixedExtra.contains(i))) {
                next.add(pts.get(i));
            } else {
                EastNorth curr = pts.get(i);
                boolean noPrev = !closed && i == 0;
                boolean noNext = !closed && i == n - 1;
                EastNorth prev = noPrev ? extrapolateTangent(pts, i, true) : getPrevAt(pts, i, closed, true);
                EastNorth nextP = noNext ? extrapolateTangent(pts, i, false) : getNextAt(pts, i, closed, true);
                double d1 = Math.hypot(curr.east() - prev.east(), curr.north() - prev.north());
                double d2 = Math.hypot(curr.east() - nextP.east(), curr.north() - nextP.north());
                double dSum = d1 + d2;

                if (dSum > lenEps) {
                    double w1 = d2 / dSum;
                    double w2 = d1 / dSum;
                    double avgX = prev.east() * w1 + nextP.east() * w2;
                    double avgY = prev.north() * w1 + nextP.north() * w2;

                    double stepLambda = l;
                    if (autoLambda) {
                        double angle = calculateAngle(prev, curr, nextP);
                        double curvatureFactor = Math.sin((Math.PI - angle) * 0.5);
                        stepLambda = l * curvatureFactor;
                    }

                    next.add(new EastNorth(curr.east() + stepLambda * (avgX - curr.east()), curr.north() + stepLambda * (avgY - curr.north())));
                } else {
                    next.add(curr);
                }
            }
        }

        if (closed) {
            next.add(next.get(0));
        }
        return next;
    }

    private static EastNorth extrapolateTangent(List<EastNorth> pts, int idx, boolean prevSide) {
        int n = pts.size();
        if (n < 3) return pts.get(idx);
        if (prevSide) {
            EastNorth p1 = pts.get(idx + 1);
            EastNorth p2 = pts.get(idx + 2);
            return new EastNorth(2 * p1.east() - p2.east(), 2 * p1.north() - p2.north());
        } else {
            EastNorth p1 = pts.get(idx - 1);
            EastNorth p2 = pts.get(idx - 2);
            return new EastNorth(2 * p1.east() - p2.east(), 2 * p1.north() - p2.north());
        }
    }

    public static List<EastNorth> smoothLaplacianWithProgress(
            List<EastNorth> points,
            int iterations,
            double lambda,
            boolean autoIterations,
            boolean autoLambda,
            boolean preserveEndpoints,
            boolean preserveCorners,
            double cornerAngleThreshold,
            boolean useTaubin,
            boolean isClosed,
            Set<Integer> fixedExtra,
            double eastNorthPerMeter,
            BooleanSupplier checkCancelled,
            Runnable onIterationDone) {
        return smoothLaplacianInternal(
            points, iterations, lambda, autoIterations, autoLambda, preserveEndpoints,
            preserveCorners, cornerAngleThreshold, useTaubin, isClosed, fixedExtra,
            eastNorthPerMeter, checkCancelled, onIterationDone
        );
    }

    private static boolean segmentsIntersect(EastNorth a1, EastNorth a2, EastNorth b1, EastNorth b2, double areaEps) {
        double o1 = orientation(a1, a2, b1, areaEps);
        double o2 = orientation(a1, a2, b2, areaEps);
        double o3 = orientation(b1, b2, a1, areaEps);
        double o4 = orientation(b1, b2, a2, areaEps);

        if (((o1 > 0 && o2 < 0) || (o1 < 0 && o2 > 0)) &&
            ((o3 > 0 && o4 < 0) || (o3 < 0 && o4 > 0))) return true;

        if (o1 == 0 && onSegment(a1, b1, a2)) return true;
        if (o2 == 0 && onSegment(a1, b2, a2)) return true;
        if (o3 == 0 && onSegment(b1, a1, b2)) return true;
        if (o4 == 0 && onSegment(b1, a2, b2)) return true;

        return false;
    }

    private static double orientation(EastNorth p, EastNorth q, EastNorth r, double areaEps) {
        double val = (q.east() - p.east()) * (r.north() - p.north()) -
                     (q.north() - p.north()) * (r.east() - p.east());
        return (val > areaEps) ? 1 : (val < -areaEps ? -1 : 0);
    }

    private static boolean onSegment(EastNorth p, EastNorth q, EastNorth r) {
        return q.east() <= Math.max(p.east(), r.east()) && q.east() >= Math.min(p.east(), r.east()) &&
               q.north() <= Math.max(p.north(), r.north()) && q.north() >= Math.min(p.north(), r.north());
    }

    private static EastNorth getPrevAt(List<EastNorth> points, int idx, boolean isClosed, boolean hasClosingDuplicate) {
        int n = points.size();
        if (isClosed) {
            if (hasClosingDuplicate && n > 2) {
                return (idx == 0) ? points.get(n - 2) : points.get(idx - 1);
            }
            if (!hasClosingDuplicate && n > 1) {
                return (idx == 0) ? points.get(n - 1) : points.get(idx - 1);
            }
        }
        return (idx > 0) ? points.get(idx - 1) : points.get(idx);
    }

    private static EastNorth getNextAt(List<EastNorth> points, int idx, boolean isClosed, boolean hasClosingDuplicate) {
        int n = points.size();
        if (isClosed) {
            if (hasClosingDuplicate && n > 2) {
                if (idx == n - 2) return points.get(0);
                if (idx == n - 1) return points.get(1);
                return points.get(idx + 1);
            }
            if (!hasClosingDuplicate && n > 1) {
                return (idx == n - 1) ? points.get(0) : points.get(idx + 1);
            }
        }
        return (idx < n - 1) ? points.get(idx + 1) : points.get(idx);
    }

    private static boolean isCornerAt(List<EastNorth> points, int idx, double angleThreshold, boolean isClosed, boolean hasClosingDuplicate) {
        if (angleThreshold <= 0) return false;
        EastNorth prev = getPrevAt(points, idx, isClosed, hasClosingDuplicate);
        EastNorth curr = points.get(idx);
        EastNorth next = getNextAt(points, idx, isClosed, hasClosingDuplicate);
        return calculateAngle(prev, curr, next) < angleThreshold;
    }

    public static double calculateAngle(EastNorth a, EastNorth b, EastNorth c) {
        double abX = a.east() - b.east();
        double abY = a.north() - b.north();
        double cbX = c.east() - b.east();
        double cbY = c.north() - b.north();

        double dot = abX * cbX + abY * cbY;
        double magAB = Math.hypot(abX, abY);
        double magCB = Math.hypot(cbX, cbY);

        if (magAB == 0 || magCB == 0) return Math.PI;

        double cos = dot / (magAB * magCB);
        cos = Math.max(-1, Math.min(1, cos));

        return Math.acos(cos);
    }

    public static class ChaikinResult {
        public final List<EastNorth> points;
        public final int[] nodeIndexMapping;

        public ChaikinResult(List<EastNorth> points, int[] nodeIndexMapping) {
            this.points = points;
            this.nodeIndexMapping = nodeIndexMapping;
        }
    }

    private static final class ChaikinPassResult {
        final List<EastNorth> points;
        final List<Boolean> fixed;
        final List<Integer> orig;
        final List<Integer> slotIds;

        ChaikinPassResult(List<EastNorth> points, List<Boolean> fixed, List<Integer> orig, List<Integer> slotIds) {
            this.points = points;
            this.fixed = fixed;
            this.orig = orig;
            this.slotIds = slotIds;
        }
    }

    private static ChaikinPassResult generateChaikinPassPoints(
            List<EastNorth> curPts, List<Boolean> curFixed, List<Integer> curOrig,
            boolean isClosed, boolean preserveCorners, double angleThreshold,
            Set<Integer> suppressSlots, double scale) {

        int m = curPts.size();
        double lenEps = 1e-9 * (scale > 0.0 ? scale : 1.0);
        List<EastNorth> nextPts = new ArrayList<>();
        List<Boolean> nextFixed = new ArrayList<>();
        List<Integer> nextOrig = new ArrayList<>();
        List<Integer> nextSlotIds = new ArrayList<>();
        int nextSlotId = 0;

        int edgeCount = isClosed ? m : m - 1;
        for (int i = 0; i < edgeCount; i++) {
            int nextIdx = (i + 1) % m;
            int prevIdx = (i - 1 + m) % m;

            EastNorth pCurr = curPts.get(i);
            EastNorth pNext = curPts.get(nextIdx);
            EastNorth pPrev = curPts.get(prevIdx);

            boolean fCurr = curFixed.get(i);
            boolean fNext = curFixed.get(nextIdx);
            int origCurr = curOrig.get(i);

            if (fCurr && fNext) {
                nextPts.add(pCurr);
                nextFixed.add(true);
                nextOrig.add(origCurr);
                nextSlotIds.add(-1);
            } else if (fCurr && !fNext) {
                nextPts.add(pCurr);
                nextFixed.add(true);
                nextOrig.add(origCurr);
                nextSlotIds.add(-1);

                int slot = nextSlotId++;
                if (!suppressSlots.contains(slot)) {
                    EastNorth generated = null;
                    boolean isPreservedSharp = preserveCorners && isCornerAt(curPts, i, angleThreshold, isClosed, false);
                    if (!isPreservedSharp && (isClosed || i > 0)) {
                        double dIn = Math.hypot(pCurr.east() - pPrev.east(), pCurr.north() - pPrev.north());
                        double dOut = Math.hypot(pNext.east() - pCurr.east(), pNext.north() - pCurr.north());
                        if (dIn > lenEps && dOut > lenEps) {
                            double u1x = (pCurr.east() - pPrev.east()) / dIn;
                            double u1y = (pCurr.north() - pPrev.north()) / dIn;
                            double u2x = (pNext.east() - pCurr.east()) / dOut;
                            double u2y = (pNext.north() - pCurr.north()) / dOut;
                            double tx = u1x + u2x;
                            double ty = u1y + u2y;
                            double tlen = Math.hypot(tx, ty);
                            if (tlen > 1e-6) {
                                tx /= tlen;
                                ty /= tlen;
                                double span = Math.min(dOut * 0.35, dIn * 0.35);
                                generated = new EastNorth(pCurr.east() + tx * span, pCurr.north() + ty * span);
                            }
                        }
                    }
                    if (generated == null) {
                        generated = new EastNorth(0.25 * pCurr.east() + 0.75 * pNext.east(),
                                                  0.25 * pCurr.north() + 0.75 * pNext.north());
                    }
                    nextPts.add(generated);
                    nextFixed.add(false);
                    nextOrig.add(-1);
                    nextSlotIds.add(slot);
                }
            } else if (!fCurr && fNext) {
                int slot = nextSlotId++;
                if (!suppressSlots.contains(slot)) {
                    int nextNextIdx = (nextIdx + 1) % m;
                    EastNorth pNextNext = curPts.get(nextNextIdx);
                    boolean isPreservedSharp = preserveCorners && isCornerAt(curPts, nextIdx, angleThreshold, isClosed, false);

                    EastNorth generated = null;
                    if (!isPreservedSharp && (isClosed || nextIdx < m - 1)) {
                        double dIn = Math.hypot(pNext.east() - pCurr.east(), pNext.north() - pCurr.north());
                        double dOut = Math.hypot(pNextNext.east() - pNext.east(), pNextNext.north() - pNext.north());
                        if (dIn > lenEps && dOut > lenEps) {
                            double u1x = (pNext.east() - pCurr.east()) / dIn;
                            double u1y = (pNext.north() - pCurr.north()) / dIn;
                            double u2x = (pNextNext.east() - pNext.east()) / dOut;
                            double u2y = (pNextNext.north() - pNext.north()) / dOut;
                            double tx = u1x + u2x;
                            double ty = u1y + u2y;
                            double tlen = Math.hypot(tx, ty);
                            if (tlen > 1e-6) {
                                tx /= tlen;
                                ty /= tlen;
                                double span = Math.min(dIn * 0.35, dOut * 0.35);
                                generated = new EastNorth(pNext.east() - tx * span, pNext.north() - ty * span);
                            }
                        }
                    }
                    if (generated == null) {
                        generated = new EastNorth(0.75 * pCurr.east() + 0.25 * pNext.east(),
                                                  0.75 * pCurr.north() + 0.25 * pNext.north());
                    }
                    nextPts.add(generated);
                    nextFixed.add(false);
                    nextOrig.add(origCurr);
                    nextSlotIds.add(slot);
                } else {
                    nextPts.add(pCurr);
                    nextFixed.add(true);
                    nextOrig.add(origCurr);
                    nextSlotIds.add(-1);
                }
            } else {
                int slot1 = nextSlotId++;
                int slot2 = nextSlotId++;
                boolean emit1 = !suppressSlots.contains(slot1);
                boolean emit2 = !suppressSlots.contains(slot2);

                if (emit1) {
                    EastNorth g1 = new EastNorth(0.75 * pCurr.east() + 0.25 * pNext.east(),
                                                 0.75 * pCurr.north() + 0.25 * pNext.north());
                    nextPts.add(g1);
                    nextFixed.add(false);
                    nextOrig.add(origCurr);
                    nextSlotIds.add(slot1);
                }
                if (emit2) {
                    EastNorth g2 = new EastNorth(0.25 * pCurr.east() + 0.75 * pNext.east(),
                                                 0.25 * pCurr.north() + 0.75 * pNext.north());
                    nextPts.add(g2);
                    nextFixed.add(false);
                    nextOrig.add(emit1 ? -1 : origCurr);
                    nextSlotIds.add(slot2);
                }
                if (!emit1 && !emit2) {
                    nextPts.add(pCurr);
                    nextFixed.add(true);
                    nextOrig.add(origCurr);
                    nextSlotIds.add(-1);
                }
            }
        }

        if (!isClosed) {
            int lastIdx = m - 1;
            nextPts.add(curPts.get(lastIdx));
            nextFixed.add(curFixed.get(lastIdx));
            nextOrig.add(curOrig.get(lastIdx));
            nextSlotIds.add(-1);
        }

        return new ChaikinPassResult(nextPts, nextFixed, nextOrig, nextSlotIds);
    }

    public static ChaikinResult subdivideChaikinTracked(
            List<EastNorth> points,
            boolean isClosed,
            int passes,
            boolean preserveEndpoints,
            boolean preserveCorners,
            double cornerAngleThreshold,
            Set<Integer> fixedIndices,
            double eastNorthPerMeter,
            BooleanSupplier checkCancelled,
            Runnable onPassDone) {

        int n = points.size();
        int distinctCount = isClosed ? n - 1 : n;
        if (distinctCount < 2) {
            int[] map = new int[n];
            for (int i = 0; i < n; i++) map[i] = i;
            return new ChaikinResult(new ArrayList<>(points), map);
        }

        double scale = eastNorthPerMeter > 0.0 ? eastNorthPerMeter : 1.0;
        double offE = points.get(0).east();
        double offN = points.get(0).north();
        double angleThreshold = preserveCorners ? cornerAngleThreshold : 0.0;

        List<EastNorth> curPts = new ArrayList<>(distinctCount);
        List<Boolean> curFixed = new ArrayList<>(distinctCount);
        List<Integer> curOrig = new ArrayList<>(distinctCount);

        for (int i = 0; i < distinctCount; i++) {
            EastNorth p = points.get(i);
            curPts.add(new EastNorth(p.east() - offE, p.north() - offN));
            curOrig.add(i);
        }
        for (int i = 0; i < distinctCount; i++) {
            boolean fixed = false;
            if (fixedIndices != null && fixedIndices.contains(i)) {
                fixed = true;
            } else if (!isClosed && preserveEndpoints && (i == 0 || i == distinctCount - 1)) {
                fixed = true;
            } else if (preserveCorners && isCornerAt(curPts, i, angleThreshold, isClosed, false)) {
                fixed = true;
            }
            curFixed.add(fixed);
        }

        SegmentGrid grid = new SegmentGrid();

        for (int pass = 0; pass < passes; pass++) {
            if (checkCancelled != null && checkCancelled.getAsBoolean()) {
                return null;
            }
            int m = curPts.size();
            if (m < 2) break;

            LongPairSet baselinePairs = grid.findIntersectingPairs(curPts, isClosed, false, scale, checkCancelled);
            if (checkCancelled != null && checkCancelled.getAsBoolean()) {
                return null;
            }

            Set<Integer> suppressSlots = new HashSet<>();
            ChaikinPassResult accepted = null;

            for (int attempt = 0; attempt < 5; attempt++) {
                ChaikinPassResult passResult = generateChaikinPassPoints(
                    curPts, curFixed, curOrig, isClosed, preserveCorners, angleThreshold, suppressSlots, scale
                );
                LongPairSet currentPairs = grid.findIntersectingPairs(passResult.points, isClosed, false, scale, checkCancelled);
                if (checkCancelled != null && checkCancelled.getAsBoolean()) {
                    return null;
                }

                Set<Integer> newOffenders = null;
                if (currentPairs.size() > 0) {
                    for (int pi = 0; pi < currentPairs.used.length; pi++) {
                        if (currentPairs.used[pi]) {
                            long pair = currentPairs.keys[pi];
                            if (!baselinePairs.contains(pair)) {
                                if (newOffenders == null) newOffenders = new HashSet<>();
                                addPairOffenders(pair, passResult.points.size(), isClosed, false, newOffenders);
                            }
                        }
                    }
                }

                if (newOffenders == null) {
                    accepted = passResult;
                    break;
                }

                boolean addedAny = false;
                for (int idx : newOffenders) {
                    if (idx < passResult.slotIds.size()) {
                        int slot = passResult.slotIds.get(idx);
                        if (slot >= 0 && suppressSlots.add(slot)) {
                            addedAny = true;
                        }
                    }
                }
                if (!addedAny) {
                    break;
                }
            }

            if (accepted != null) {
                curPts = accepted.points;
                curFixed = accepted.fixed;
                curOrig = accepted.orig;
            }
            if (onPassDone != null) {
                onPassDone.run();
            }
            if (accepted == null) {
                break;
            }
        }

        List<EastNorth> outPts = new ArrayList<>(curPts.size() + (isClosed ? 1 : 0));
        for (EastNorth p : curPts) {
            outPts.add(new EastNorth(p.east() + offE, p.north() + offN));
        }

        if (isClosed && !outPts.isEmpty()) {
            outPts.add(outPts.get(0));
            curOrig.add(curOrig.get(0));
        }

        int[] map = new int[curOrig.size()];
        for (int i = 0; i < curOrig.size(); i++) {
            map[i] = curOrig.get(i);
        }

        return new ChaikinResult(outPts, map);
    }
}
