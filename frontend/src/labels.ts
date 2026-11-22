import type { EquipmentStatus, ItemCondition } from './types';

export const CONDITION_LABELS: Record<ItemCondition, string> = {
  NEW: 'Nowy',
  GOOD: 'Dobry',
  WORN: 'Zuzyty',
  DAMAGED: 'Uszkodzony',
};

// Status egzemplarza = czy w ogole mozna go wypozyczac; zajetosc w danym terminie wynika z rezerwacji
export const STATUS_LABELS: Record<EquipmentStatus, string> = {
  AVAILABLE: 'DOSTEPNY',
  IN_SERVICE: 'W SERWISIE',
  RETIRED: 'WYCOFANY',
};

// "klucz: wartosc" lines -> { klucz: "wartosc" }
export function parseConditionDetails(text: string): Record<string, string> {
  const result: Record<string, string> = {};
  text.split('\n').forEach((line) => {
    const idx = line.indexOf(':');
    if (idx > 0) {
      const key = line.slice(0, idx).trim();
      const value = line.slice(idx + 1).trim();
      if (key && value) result[key] = value;
    }
  });
  return result;
}

// { klucz: "wartosc" } -> "klucz: wartosc" lines
export function detailsToText(details?: Record<string, any> | null): string {
  return details ? Object.entries(details).map(([k, v]) => `${k}: ${v}`).join('\n') : '';
}
