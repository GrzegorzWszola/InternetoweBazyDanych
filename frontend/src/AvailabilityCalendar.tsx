import { useState } from 'react';
import type { BookedPeriod } from './types';

const MONTH_NAMES = [
  'Styczen', 'Luty', 'Marzec', 'Kwiecien', 'Maj', 'Czerwiec',
  'Lipiec', 'Sierpien', 'Wrzesien', 'Pazdziernik', 'Listopad', 'Grudzien',
];
const WEEKDAYS = ['Pn', 'Wt', 'Sr', 'Cz', 'Pt', 'Sb', 'Nd'];

/** Local date -> 'YYYY-MM-DD' (no UTC shift, unlike toISOString) */
export function toDateStr(d: Date): string {
  const m = String(d.getMonth() + 1).padStart(2, '0');
  const day = String(d.getDate()).padStart(2, '0');
  return `${d.getFullYear()}-${m}-${day}`;
}

/** Active reservations overlapping [start, end] (ISO strings compare correctly as text) */
export function findConflicts(periods: BookedPeriod[], start: string, end: string): BookedPeriod[] {
  if (!start || !end || start > end) return [];
  return periods.filter((p) => p.startDate <= end && p.endDate >= start);
}

interface Props {
  periods: BookedPeriod[];
  selectedStart: string;
  selectedEnd: string;
  loading?: boolean;
  monthsShown?: number;
}

/**
 * Read-only month view of booked days of one unit. Dates are still picked in the form inputs;
 * the arrows only change the months shown.
 */
export function AvailabilityCalendar({ periods, selectedStart, selectedEnd, loading, monthsShown = 2 }: Props) {
  const today = new Date();
  const todayStr = toDateStr(today);
  const [offset, setOffset] = useState(0);

  const dayState = (dateStr: string): 'pending' | 'booked' | null => {
    let state: 'pending' | 'booked' | null = null;
    for (const p of periods) {
      if (p.startDate <= dateStr && p.endDate >= dateStr) {
        if (p.status !== 'PENDING') return 'booked';
        state = 'pending';
      }
    }
    return state;
  };

  const hasSelection = !!selectedStart && !!selectedEnd && selectedStart <= selectedEnd;
  const isSelected = (dateStr: string) =>
    hasSelection ? dateStr >= selectedStart && dateStr <= selectedEnd : dateStr === selectedStart;

  const months = Array.from({ length: monthsShown }, (_, i) => {
    const first = new Date(today.getFullYear(), today.getMonth() + offset + i, 1);
    const daysInMonth = new Date(first.getFullYear(), first.getMonth() + 1, 0).getDate();
    const leading = (first.getDay() + 6) % 7; // Monday = 0
    const cells: (string | null)[] = Array(leading).fill(null);
    for (let d = 1; d <= daysInMonth; d++) {
      cells.push(toDateStr(new Date(first.getFullYear(), first.getMonth(), d)));
    }
    return { key: `${first.getFullYear()}-${first.getMonth()}`, title: `${MONTH_NAMES[first.getMonth()]} ${first.getFullYear()}`, cells };
  });

  return (
    <div className="avail-calendar">
      <div className="avail-nav">
        <button type="button" className="btn btn-outline btn-sm" disabled={offset <= 0} onClick={() => setOffset(offset - 1)}>
          &lsaquo; Poprzedni
        </button>
        <span className="avail-nav-title">{loading ? 'Wczytywanie terminow...' : 'Zajetosc egzemplarza'}</span>
        <button type="button" className="btn btn-outline btn-sm" disabled={offset >= 10} onClick={() => setOffset(offset + 1)}>
          Nastepny &rsaquo;
        </button>
      </div>

      <div className="avail-months">
        {months.map((m) => (
          <div key={m.key} className="avail-month">
            <div className="avail-month-title">{m.title}</div>
            <div className="avail-grid">
              {WEEKDAYS.map((w) => (
                <div key={w} className="avail-weekday">{w}</div>
              ))}
              {m.cells.map((dateStr, idx) => {
                if (!dateStr) return <div key={`e${idx}`} />;
                const state = dayState(dateStr);
                const selected = isSelected(dateStr);
                const classes = ['avail-day'];
                if (dateStr < todayStr) classes.push('past');
                if (state) classes.push(state);
                if (selected) classes.push('selected');
                if (selected && state) classes.push('conflict');
                if (dateStr === todayStr) classes.push('today');
                const title =
                  state === 'booked' ? 'Zajete' : state === 'pending' ? 'Wniosek oczekuje na decyzje' : 'Wolne';
                return (
                  <div key={dateStr} className={classes.join(' ')} title={`${dateStr}: ${title}`}>
                    {Number(dateStr.slice(8))}
                  </div>
                );
              })}
            </div>
          </div>
        ))}
      </div>

      <div className="avail-legend">
        <span><i className="avail-swatch free" /> Wolne</span>
        <span><i className="avail-swatch pending" /> Wniosek oczekujacy</span>
        <span><i className="avail-swatch booked" /> Zajete</span>
        <span><i className="avail-swatch selected" /> Wybrany termin</span>
      </div>
    </div>
  );
}
