import { useEffect, useState } from 'react';
import { api } from './api';
import type { Category, Department, Equipment, EquipmentPayload, EquipmentStatus, HazardClass, ItemCondition } from './types';
import { CONDITION_LABELS, STATUS_LABELS, detailsToText, parseConditionDetails } from './labels';

/*
 * Admin panel "Sprzet" (F8): equipment units, adding a new model with its first unit,
 * adding further units of an existing model, editing, status changes, deleting, and categories.
 * A model (equipment_model) holds the specification shared by its units (equipment_item).
 */

interface Props {
  showNotification: (text: string, type?: 'success' | 'error') => void;
  openHistory: (itemId: number, title: string) => void;
  /** Called after a change, so the catalog and the category filter in App reload */
  onDataChanged: () => void;
}

type FormMode = 'create' | 'edit' | 'addItem';

interface FormState {
  mode: FormMode;
  itemId?: number;
  modelId?: number;
  modelName?: string;
  name: string;
  description: string;
  categoryId: string;
  departmentId: string;
  hazardClassId: string;
  specsText: string;
  inventoryNumber: string;
  serialNumber: string;
  status: EquipmentStatus;
  condition: ItemCondition;
  conditionText: string;
  error: string | null;
  saving: boolean;
}

const emptyForm = (mode: FormMode): FormState => ({
  mode,
  name: '',
  description: '',
  categoryId: '',
  departmentId: '',
  hazardClassId: '',
  specsText: '',
  inventoryNumber: '',
  serialNumber: '',
  status: 'AVAILABLE',
  condition: 'NEW',
  conditionText: '',
  error: null,
  saving: false,
});

/** Full update request built from a unit, with some fields replaced (PUT needs every field) */
function toPayload(item: Equipment, overrides: Partial<EquipmentPayload> = {}): EquipmentPayload {
  return {
    categoryId: item.categoryId as number,
    departmentId: item.departmentId as number,
    hazardClassId: item.hazardClassId ?? undefined,
    name: item.name,
    description: item.description ?? undefined,
    specs: item.specs ?? undefined,
    inventoryNumber: item.inventoryNumber,
    serialNumber: item.serialNumber,
    status: item.status,
    condition: item.condition,
    conditionDetails: item.conditionDetails ?? undefined,
    ...overrides,
  };
}

export function AdminEquipmentPanel({ showNotification, openHistory, onDataChanged }: Props) {
  const [items, setItems] = useState<Equipment[]>([]);
  const [categories, setCategories] = useState<Category[]>([]);
  const [departments, setDepartments] = useState<Department[]>([]);
  const [hazardClasses, setHazardClasses] = useState<HazardClass[]>([]);
  const [loading, setLoading] = useState(true);
  const [filter, setFilter] = useState('');
  const [form, setForm] = useState<FormState | null>(null);
  const [deleteTarget, setDeleteTarget] = useState<Equipment | null>(null);
  const [deleteError, setDeleteError] = useState<string | null>(null);
  const [newCategory, setNewCategory] = useState('');
  const [categoryNames, setCategoryNames] = useState<Record<number, string>>({});

  const load = async () => {
    setLoading(true);
    try {
      const [eq, cats, deps, hazards] = await Promise.all([
        api.listEquipment({ size: 100 }),
        api.listCategories(),
        api.listDepartments(),
        api.listHazardClasses(),
      ]);
      setItems([...(eq.content || [])].sort((a, b) => a.inventoryNumber.localeCompare(b.inventoryNumber)));
      const sortedCats = [...cats].sort((a, b) => a.name.localeCompare(b.name));
      setCategories(sortedCats);
      setCategoryNames(Object.fromEntries(sortedCats.map((c) => [c.id, c.name])));
      setDepartments(deps);
      setHazardClasses(hazards);
    } catch (err: any) {
      showNotification(err.message, 'error');
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    load();
  }, []);

  const afterChange = async (text: string) => {
    showNotification(text);
    await load();
    onDataChanged();
  };

  const unitsOfModel = (modelId?: number) => items.filter((i) => i.modelId === modelId).length;

  // ---------- form (create / edit / add unit)
  const openCreate = () => {
    setForm({
      ...emptyForm('create'),
      categoryId: categories[0] ? String(categories[0].id) : '',
      departmentId: departments[0] ? String(departments[0].id) : '',
    });
  };

  const openEdit = (item: Equipment) => {
    setForm({
      ...emptyForm('edit'),
      itemId: item.id,
      modelId: item.modelId,
      name: item.name,
      description: item.description ?? '',
      categoryId: item.categoryId ? String(item.categoryId) : '',
      departmentId: item.departmentId ? String(item.departmentId) : '',
      hazardClassId: item.hazardClassId ? String(item.hazardClassId) : '',
      specsText: detailsToText(item.specs),
      inventoryNumber: item.inventoryNumber,
      serialNumber: item.serialNumber ?? '',
      status: item.status,
      condition: item.condition ?? 'GOOD',
      conditionText: detailsToText(item.conditionDetails),
    });
  };

  const openAddItem = (item: Equipment) => {
    setForm({ ...emptyForm('addItem'), modelId: item.modelId, modelName: item.name });
  };

  const updateForm = (patch: Partial<FormState>) => setForm((f) => (f ? { ...f, ...patch } : f));

  const submitForm = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!form) return;
    updateForm({ saving: true, error: null });
    try {
      const conditionDetails = parseConditionDetails(form.conditionText);
      if (form.mode === 'addItem') {
        await api.createEquipmentItem({
          modelId: form.modelId as number,
          inventoryNumber: form.inventoryNumber.trim(),
          serialNumber: form.serialNumber.trim(),
          status: form.status,
          condition: form.condition,
          conditionDetails,
        });
        setForm(null);
        await afterChange(`Dodano egzemplarz ${form.inventoryNumber.trim()} modelu ${form.modelName}.`);
        return;
      }
      const payload: EquipmentPayload = {
        categoryId: Number(form.categoryId),
        departmentId: Number(form.departmentId),
        hazardClassId: form.hazardClassId ? Number(form.hazardClassId) : undefined,
        name: form.name.trim(),
        description: form.description.trim() || undefined,
        specs: parseConditionDetails(form.specsText),
        inventoryNumber: form.inventoryNumber.trim(),
        serialNumber: form.serialNumber.trim() || undefined,
        status: form.status,
        condition: form.condition,
        conditionDetails,
      };
      if (form.mode === 'create') {
        await api.createEquipment(payload);
        setForm(null);
        await afterChange(`Dodano sprzet ${payload.name} (${payload.inventoryNumber}).`);
      } else {
        await api.updateEquipment(form.itemId as number, payload);
        setForm(null);
        await afterChange(`Zapisano zmiany: ${payload.name} (${payload.inventoryNumber}).`);
      }
    } catch (err: any) {
      updateForm({ saving: false, error: err.message });
    }
  };

  // ---------- quick status change
  const changeStatus = async (item: Equipment, status: EquipmentStatus) => {
    try {
      await api.updateEquipment(item.id, toPayload(item, { status }));
      await afterChange(`${item.inventoryNumber}: status ${STATUS_LABELS[status]}.`);
    } catch (err: any) {
      showNotification(err.message, 'error');
    }
  };

  // ---------- delete
  const confirmDelete = async () => {
    if (!deleteTarget) return;
    try {
      await api.deleteEquipment(deleteTarget.id);
      const label = deleteTarget.inventoryNumber;
      setDeleteTarget(null);
      await afterChange(`Usunieto egzemplarz ${label}.`);
    } catch (err: any) {
      setDeleteError(err.message);
    }
  };

  // ---------- categories
  const addCategory = async () => {
    if (!newCategory.trim()) return;
    try {
      await api.createCategory(newCategory.trim());
      setNewCategory('');
      await afterChange('Dodano kategorie.');
    } catch (err: any) {
      showNotification(err.message, 'error');
    }
  };

  const renameCategory = async (c: Category) => {
    try {
      await api.updateCategory(c.id, (categoryNames[c.id] ?? '').trim());
      await afterChange('Zmieniono nazwe kategorii.');
    } catch (err: any) {
      showNotification(err.message, 'error');
    }
  };

  const removeCategory = async (c: Category) => {
    try {
      await api.deleteCategory(c.id);
      await afterChange(`Usunieto kategorie ${c.name}.`);
    } catch (err: any) {
      showNotification(err.message, 'error');
    }
  };

  const q = filter.trim().toLowerCase();
  const visible = q
    ? items.filter((i) =>
        [i.name, i.inventoryNumber, i.serialNumber, i.categoryName, i.departmentName]
          .some((v) => (v ?? '').toLowerCase().includes(q)))
    : items;

  return (
    <div className="tab-pane">
      <div className="section-header">
        <div>
          <h2>Zarzadzanie sprzetem</h2>
          <p>Egzemplarze sprzetu, ich status i stan techniczny oraz kategorie (F8). Sprzet WYCOFANY widza tylko administratorzy.</p>
        </div>
        <div className="search-bar">
          <input
            type="text"
            placeholder="Filtruj: nazwa, nr inw., nr ser., kategoria..."
            value={filter}
            onChange={(e) => setFilter(e.target.value)}
          />
          <button className="btn btn-primary" onClick={openCreate}>+ Nowy sprzet</button>
        </div>
      </div>

      {loading ? (
        <div className="loader">Wczytywanie sprzetu...</div>
      ) : visible.length === 0 ? (
        <div className="empty-state">Brak sprzetu.</div>
      ) : (
        <div className="table-responsive">
          <table className="data-table admin-equipment-table">
            <thead>
              <tr>
                <th>Nr inwentarzowy</th>
                <th>Sprzet (model)</th>
                <th>Kategoria / wydzial</th>
                <th>Wymagany poziom</th>
                <th>Stan</th>
                <th>Status</th>
                <th>Akcje</th>
              </tr>
            </thead>
            <tbody>
              {visible.map((item) => (
                <tr key={item.id}>
                  <td>
                    <code>{item.inventoryNumber}</code>
                    <br />
                    <small className="text-muted">ser.: {item.serialNumber}</small>
                  </td>
                  <td>
                    <strong>{item.name}</strong>
                    <br />
                    <small className="text-muted">egzemplarzy modelu: {unitsOfModel(item.modelId)}</small>
                  </td>
                  <td>
                    {item.categoryName}
                    <br />
                    <small className="text-muted">{item.departmentName}</small>
                  </td>
                  <td>{item.hazardRequiredLevel ? `${item.hazardRequiredLevel} (${item.hazardClassName})` : '-'}</td>
                  <td>
                    {item.condition && (
                      <span className={`badge condition-badge condition-${item.condition.toLowerCase()}`}>
                        {CONDITION_LABELS[item.condition]}
                      </span>
                    )}
                  </td>
                  <td>
                    <select
                      className="select-sm"
                      value={item.status}
                      onChange={(e) => changeStatus(item, e.target.value as EquipmentStatus)}
                      aria-label={`Status ${item.inventoryNumber}`}
                    >
                      {(Object.keys(STATUS_LABELS) as EquipmentStatus[]).map((s) => (
                        <option key={s} value={s}>{STATUS_LABELS[s]}</option>
                      ))}
                    </select>
                  </td>
                  <td>
                    <div className="admin-actions">
                      <button className="btn btn-outline btn-sm" onClick={() => openEdit(item)}>Edytuj</button>
                      <button className="btn btn-outline btn-sm" onClick={() => openAddItem(item)}>+ Egzemplarz</button>
                      <button
                        className="btn btn-outline btn-sm"
                        onClick={() => openHistory(item.id, `${item.name} (${item.inventoryNumber})`)}
                      >
                        Historia
                      </button>
                      <button
                        className="btn btn-danger btn-sm"
                        onClick={() => {
                          setDeleteError(null);
                          setDeleteTarget(item);
                        }}
                      >
                        Usun
                      </button>
                    </div>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}

      {/* Categories */}
      <div className="admin-card">
        <h3>Kategorie</h3>
        <table className="data-table">
          <thead>
            <tr>
              <th>Nazwa</th>
              <th>Egzemplarzy</th>
              <th>Akcje</th>
            </tr>
          </thead>
          <tbody>
            {categories.map((c) => {
              const count = items.filter((i) => i.categoryId === c.id).length;
              const changed = (categoryNames[c.id] ?? '').trim() !== c.name;
              return (
                <tr key={c.id}>
                  <td>
                    <input
                      className="input-sm"
                      value={categoryNames[c.id] ?? ''}
                      maxLength={100}
                      onChange={(e) => setCategoryNames({ ...categoryNames, [c.id]: e.target.value })}
                      aria-label={`Nazwa kategorii ${c.name}`}
                    />
                  </td>
                  <td>{count}</td>
                  <td>
                    <div className="admin-actions">
                      <button
                        className="btn btn-outline btn-sm"
                        disabled={!changed || !(categoryNames[c.id] ?? '').trim()}
                        onClick={() => renameCategory(c)}
                      >
                        Zapisz nazwe
                      </button>
                      <button
                        className="btn btn-danger btn-sm"
                        disabled={count > 0}
                        title={count > 0 ? 'Kategoria zawiera sprzet' : undefined}
                        onClick={() => removeCategory(c)}
                      >
                        Usun
                      </button>
                    </div>
                  </td>
                </tr>
              );
            })}
            <tr>
              <td>
                <input
                  className="input-sm"
                  placeholder="Nowa kategoria"
                  maxLength={100}
                  value={newCategory}
                  onChange={(e) => setNewCategory(e.target.value)}
                  onKeyDown={(e) => {
                    if (e.key === 'Enter') addCategory();
                  }}
                />
              </td>
              <td />
              <td>
                <button className="btn btn-primary btn-sm" disabled={!newCategory.trim()} onClick={addCategory}>
                  Dodaj kategorie
                </button>
              </td>
            </tr>
          </tbody>
        </table>
        <p className="hint">Kategorii, w ktorej jest sprzet, nie mozna usunac.</p>
      </div>

      {/* Create / edit / add unit dialog */}
      {form && (
        <div className="modal-backdrop" onClick={() => setForm(null)}>
          <div className="modal-content modal-wide" onClick={(e) => e.stopPropagation()}>
            <div className="modal-header">
              <h3>
                {form.mode === 'create' && 'Nowy sprzet (model i pierwszy egzemplarz)'}
                {form.mode === 'edit' && `Edycja: ${form.inventoryNumber}`}
                {form.mode === 'addItem' && `Nowy egzemplarz: ${form.modelName}`}
              </h3>
              <button className="btn-close" onClick={() => setForm(null)}>Zamknij</button>
            </div>

            <form onSubmit={submitForm} className="booking-form">
              {form.error && <div className="alert alert-error">{form.error}</div>}

              {form.mode !== 'addItem' && (
                <>
                  <h4 className="form-section">Model (specyfikacja)</h4>
                  {form.mode === 'edit' && unitsOfModel(form.modelId) > 1 && (
                    <div className="alert alert-warning">
                      Zmiany w tej sekcji dotycza wszystkich {unitsOfModel(form.modelId)} egzemplarzy tego modelu.
                    </div>
                  )}
                  <div className="form-group">
                    <label>Nazwa</label>
                    <input required maxLength={150} value={form.name} onChange={(e) => updateForm({ name: e.target.value })} />
                  </div>
                  <div className="form-group">
                    <label>Opis</label>
                    <textarea rows={2} value={form.description} onChange={(e) => updateForm({ description: e.target.value })} />
                  </div>
                  <div className="form-row">
                    <div className="form-group">
                      <label>Kategoria</label>
                      <select required value={form.categoryId} onChange={(e) => updateForm({ categoryId: e.target.value })}>
                        {categories.map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}
                      </select>
                    </div>
                    <div className="form-group">
                      <label>Wydzial</label>
                      <select required value={form.departmentId} onChange={(e) => updateForm({ departmentId: e.target.value })}>
                        {departments.map((d) => <option key={d.id} value={d.id}>{d.name}</option>)}
                      </select>
                    </div>
                  </div>
                  <div className="form-group">
                    <label>Klasa sprzetu specjalistycznego (F9)</label>
                    <select value={form.hazardClassId} onChange={(e) => updateForm({ hazardClassId: e.target.value })}>
                      <option value="">Brak - sprzet ogolnodostepny</option>
                      {hazardClasses.map((h) => (
                        <option key={h.id} value={h.id}>{h.name} (wymagany poziom: {h.requiredLevel})</option>
                      ))}
                    </select>
                  </div>
                  <div className="form-group">
                    <label>Parametry techniczne (jedna linia = &quot;nazwa: wartosc&quot;)</label>
                    <textarea
                      rows={3}
                      className="textarea-mono"
                      placeholder={'cpu: Intel i7\nram: 32GB'}
                      value={form.specsText}
                      onChange={(e) => updateForm({ specsText: e.target.value })}
                    />
                  </div>
                  <h4 className="form-section">Egzemplarz</h4>
                </>
              )}

              <div className="form-row">
                <div className="form-group">
                  <label>Nr inwentarzowy</label>
                  <input required maxLength={100} value={form.inventoryNumber} onChange={(e) => updateForm({ inventoryNumber: e.target.value })} />
                </div>
                <div className="form-group">
                  <label>Nr seryjny{form.mode === 'addItem' ? '' : ' (pusty = nr inwentarzowy)'}</label>
                  <input
                    required={form.mode === 'addItem'}
                    maxLength={100}
                    value={form.serialNumber}
                    onChange={(e) => updateForm({ serialNumber: e.target.value })}
                  />
                </div>
              </div>
              <div className="form-row">
                <div className="form-group">
                  <label>Status</label>
                  <select value={form.status} onChange={(e) => updateForm({ status: e.target.value as EquipmentStatus })}>
                    {(Object.keys(STATUS_LABELS) as EquipmentStatus[]).map((s) => (
                      <option key={s} value={s}>{STATUS_LABELS[s]}</option>
                    ))}
                  </select>
                </div>
                <div className="form-group">
                  <label>Stan techniczny</label>
                  <select value={form.condition} onChange={(e) => updateForm({ condition: e.target.value as ItemCondition })}>
                    {(Object.keys(CONDITION_LABELS) as ItemCondition[]).map((c) => (
                      <option key={c} value={c}>{CONDITION_LABELS[c]}</option>
                    ))}
                  </select>
                </div>
              </div>
              <div className="form-group">
                <label>Szczegoly stanu (jedna linia = &quot;element: opis&quot;)</label>
                <textarea
                  rows={3}
                  className="textarea-mono"
                  placeholder={'obudowa: bez uszkodzen\nbateria: 95% pojemnosci'}
                  value={form.conditionText}
                  onChange={(e) => updateForm({ conditionText: e.target.value })}
                />
              </div>

              <div className="modal-actions">
                <button type="button" className="btn btn-outline" onClick={() => setForm(null)}>Anuluj</button>
                <button type="submit" className="btn btn-primary" disabled={form.saving}>
                  {form.mode === 'edit' ? 'Zapisz zmiany' : 'Dodaj'}
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      {/* Delete dialog */}
      {deleteTarget && (
        <div className="modal-backdrop" onClick={() => setDeleteTarget(null)}>
          <div className="modal-content" onClick={(e) => e.stopPropagation()}>
            <div className="modal-header">
              <h3>Usuniecie egzemplarza</h3>
              <button className="btn-close" onClick={() => setDeleteTarget(null)}>Zamknij</button>
            </div>
            <p className="item-summary">
              <strong>{deleteTarget.name}</strong>, nr inw. <code>{deleteTarget.inventoryNumber}</code>
              <br />
              Usuniecia nie da sie cofnac.
              {unitsOfModel(deleteTarget.modelId) === 1 && ' To ostatni egzemplarz - model tez zostanie usuniety.'}
              <br />
              Sprzetu z historia wypozyczen nie mozna usunac - ustaw mu status WYCOFANY.
            </p>
            {deleteError && <div className="alert alert-error">{deleteError}</div>}
            <div className="modal-actions">
              <button className="btn btn-outline" onClick={() => setDeleteTarget(null)}>Anuluj</button>
              {deleteError ? (
                <button
                  className="btn btn-primary"
                  onClick={async () => {
                    const target = deleteTarget;
                    setDeleteTarget(null);
                    await changeStatus(target, 'RETIRED');
                  }}
                >
                  Ustaw WYCOFANY
                </button>
              ) : (
                <button className="btn btn-danger" onClick={confirmDelete}>Usun</button>
              )}
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
