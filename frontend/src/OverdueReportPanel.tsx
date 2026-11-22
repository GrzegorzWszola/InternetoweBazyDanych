import { useEffect, useState } from 'react';
import { api } from './api';
import type { OverdueEntry } from './types';
import { toDateStr } from './AvailabilityCalendar';

/*
 * Overdue returns report (F11, use case 5.4): loans with status ISSUED whose end date has passed.
 * "Stan na dzien" lets the admin look at another day, e.g. which current loans will be overdue next week.
 */

interface Props {
  showNotification: (text: string, type?: 'success' | 'error') => void;
  openHistory: (itemId: number, title: string) => void;
}

function shiftDays(days: number): string {
  const d = new Date();
  d.setDate(d.getDate() + days);
  return toDateStr(d);
}

export function OverdueReportPanel({ showNotification, openHistory }: Props) {
  const today = toDateStr(new Date());
  const [asOf, setAsOf] = useState(today);
  const [entries, setEntries] = useState<OverdueEntry[]>([]);
  const [loading, setLoading] = useState(true);

  const load = async (day: string) => {
    setLoading(true);
    try {
      setEntries(await api.getOverdueReport(day));
    } catch (err: any) {
      showNotification(err.message, 'error');
      setEntries([]);
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    if (asOf) load(asOf);
  }, [asOf]);

  const isToday = asOf === today;
  const totalDays = entries.reduce((sum, e) => sum + e.daysOverdue, 0);

  return (
    <div className="tab-pane">
      <div className="section-header">
        <div>
          <h2>Raport przeterminowanych zwrotow</h2>
          <p>Sprzet wydany i niezwrocony mimo uplywu terminu zwrotu (F11).</p>
        </div>
        <div className="search-bar report-controls">
          <label className="report-date">
            Stan na dzien
            <input type="date" value={asOf} onChange={(e) => setAsOf(e.target.value)} />
          </label>
          <button className="btn btn-outline btn-sm" disabled={isToday} onClick={() => setAsOf(today)}>Dzis</button>
          <button className="btn btn-outline btn-sm" onClick={() => setAsOf(shiftDays(7))}>Za tydzien</button>
          <button className="btn btn-outline btn-sm" onClick={() => load(asOf)}>Odswiez</button>
        </div>
      </div>

      {!isToday && (
        <div className="alert alert-warning">
          Podglad na dzien {asOf}: raport zaklada, ze do tego dnia nikt nie zwroci wydanego sprzetu.
        </div>
      )}

      {loading ? (
        <div className="loader">Wczytywanie raportu...</div>
      ) : entries.length === 0 ? (
        <div className="empty-state">Brak przeterminowanych zwrotow na dzien {asOf}.</div>
      ) : (
        <>
          <p className="history-summary">
            Przeterminowanych wypozyczen: <strong>{entries.length}</strong>
            {' | '}lacznie dni po terminie: <strong>{totalDays}</strong>
            {' | '}najdluzej: <strong>{entries[0].daysOverdue} dni</strong>
          </p>
          <div className="table-responsive">
            <table className="data-table">
              <thead>
                <tr>
                  <th>Wniosek</th>
                  <th>Uzytkownik</th>
                  <th>Sprzet</th>
                  <th>Okres</th>
                  <th>Wydano</th>
                  <th>Po terminie</th>
                  <th />
                </tr>
              </thead>
              <tbody>
                {entries.map((e) => (
                  <tr key={e.reservationId}>
                    <td>#{e.reservationId}</td>
                    <td>
                      <strong>{e.userName}</strong>
                      <br />
                      <a href={`mailto:${e.userEmail}`}><small>{e.userEmail}</small></a>
                    </td>
                    <td>
                      <strong>{e.equipmentName}</strong>
                      {e.longTerm && <span className="badge long-term-badge">DLUGOTERMINOWA</span>}
                      <br />
                      <code>{e.inventoryNumber}</code>
                    </td>
                    <td>{e.startDate} do <strong>{e.endDate}</strong></td>
                    <td>{e.issuedAt ? e.issuedAt.slice(0, 10) : '-'}</td>
                    <td>
                      <span className="badge status-badge status-rejected">
                        {e.daysOverdue} {e.daysOverdue === 1 ? 'dzien' : 'dni'}
                      </span>
                    </td>
                    <td>
                      <button
                        className="btn btn-outline btn-sm"
                        onClick={() => openHistory(e.itemId, `${e.equipmentName} (${e.inventoryNumber})`)}
                      >
                        Historia
                      </button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <p className="hint">Zwrot przyjmuje sie w zakladce "Rezerwacje (Admin)" przyciskiem "Przyjmij zwrot".</p>
        </>
      )}
    </div>
  );
}
