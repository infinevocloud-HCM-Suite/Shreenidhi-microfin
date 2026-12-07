import { describe, expect, it } from 'vitest';
import { getAllowedMenuItems, getFirstAllowedPath, splitBottomNav } from './menu';

describe('menu registry filtered by actions (rule 17/18)', () => {
  it('hides Home without home.view and shows it with it', () => {
    expect(getAllowedMenuItems([]).map((i) => i.key)).not.toContain('home');
    expect(getAllowedMenuItems(['other.action']).map((i) => i.key)).not.toContain('home');
    expect(getAllowedMenuItems(['home.view']).map((i) => i.key)).toContain('home');
  });

  it('lands on the first allowed path, or none', () => {
    expect(getFirstAllowedPath(['home.view'])).toBe('/app/home');
    expect(getFirstAllowedPath([])).toBeNull();
  });
});

describe('phone bottom bar split (rule 18: up to 5 entries plus More)', () => {
  it('keeps up to 5 entries in the bar with nothing under More', () => {
    expect(splitBottomNav([1, 2, 3, 4, 5])).toEqual({ main: [1, 2, 3, 4, 5], overflow: [] });
  });

  it('puts entries beyond 5 under More', () => {
    expect(splitBottomNav([1, 2, 3, 4, 5, 6, 7])).toEqual({ main: [1, 2, 3, 4, 5], overflow: [6, 7] });
  });
});
