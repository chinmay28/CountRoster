import { describe, it, expect } from 'vitest';
import { donutArcPath, percentShares } from './donut.ts';

describe('percentShares', () => {
  it('splits clean fractions', () => {
    expect(percentShares([300, 100])).toEqual([75, 25]);
  });

  it('sums to exactly 100 when rounding would drift', () => {
    // Thirds round to 33 each (99); largest remainder tops one back up.
    const shares = percentShares([1, 1, 1]);
    expect(shares.reduce((s, v) => s + v, 0)).toBe(100);
    expect(shares.sort()).toEqual([33, 33, 34]);
  });

  it('gives every point to a lone contributor', () => {
    expect(percentShares([0, 5, 0])).toEqual([0, 100, 0]);
  });

  it('returns zeros when nothing has been logged', () => {
    expect(percentShares([0, 0])).toEqual([0, 0]);
  });

  it('keeps the sign of a negative value, as a share of the net sum', () => {
    // Net 100: the positives overshoot and the negative pulls it back.
    expect(percentShares([150, -50])).toEqual([150, -50]);
    const shares = percentShares([2039.3, 1459.55, 454.49, -95, -1039.5, -185]);
    expect(shares.reduce((s, v) => s + v, 0)).toBe(100);
    expect(shares.slice(3).every((v) => v < 0)).toBe(true);
  });

  it('returns zeros when the values net to nothing or less', () => {
    expect(percentShares([20, -20])).toEqual([0, 0]);
    expect(percentShares([20, -50])).toEqual([0, 0]);
  });
});

describe('donutArcPath', () => {
  it('starts a slice at 12 o\'clock on the outer radius', () => {
    const path = donutArcPath(0, 0.25, 80, 80, 76, 50);
    // First point: cx + r·cos(−90°), cy + r·sin(−90°) = (80, 4).
    expect(path.startsWith('M 80 4 ')).toBe(true);
    // A quarter slice is a minor arc.
    expect(path).toContain('A 76 76 0 0 1');
  });

  it('uses the large-arc flag past half the circle', () => {
    const path = donutArcPath(0, 0.75, 80, 80, 76, 50);
    expect(path).toContain('A 76 76 0 1 1');
  });
});
