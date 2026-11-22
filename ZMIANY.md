# Zmiany od commita `7b9f466` („New changes”)

Zebrane zmiany z prac 19–22.11.2026. Instrukcja uruchomienia: [README.md](README.md).

## Po pobraniu zmian – koniecznie

Zmienił się schemat bazy i konfiguracja, więc:

```powershell
docker compose down -v          # usuwa stare dane
docker compose up -d postgres   # nowa baza z db/init.sql
```
Potem w osobnych terminalach (z katalogu `InternetoweBazyDanych`):
```powershell
cd backend; .\mvnw.cmd clean spring-boot:run
```
```powershell
cd frontend; npm install; npm run dev
```

- Baza działa teraz na porcie **5433** (`docker-compose.yml`), backend łączy się z `localhost:5433/postgres`
  (dane logowania wpisane w `application.properties`, zgodne z `.env`).
- Nowe konto testowe: `student@example.com` (Student, poziom BASIC), hasło `password123`.

---

## 1. Sprzęt: model + egzemplarz ze stanem technicznym

- `equipment_item` ma nowe kolumny **`condition`** (NEW / GOOD / WORN / DAMAGED) i **`condition_details`** (JSONB,
  np. rysy, kondycja baterii) – stan konkretnej sztuki, w odróżnieniu od specyfikacji modelu (`equipment_model.specs`).
- Numer seryjny jest osobno od inwentarzowego.
- Nowe endpointy: `GET /api/equipment-models`, `POST /api/equipment-items` (kolejny egzemplarz modelu),
  `PATCH /api/equipment/{id}/condition`.
- Przyjęcie zwrotu aktualizuje stan egzemplarza (formularz zwrotu ze stanem i szczegółami).
- Usuwanie: egzemplarza z historią wypożyczeń nie da się usunąć (komunikat podpowiada status WYCOFANY);
  model jest usuwany razem z ostatnim egzemplarzem.

## 2. Poprawka: zatwierdzenie wniosku blokowało sprzęt na zawsze

Wcześniej zatwierdzenie i wydanie ustawiały egzemplarzowi status `IN_SERVICE`, a składanie wniosku odrzucało sprzęt
inny niż `AVAILABLE` – po zatwierdzeniu jednego wniosku nie dało się zarezerwować **żadnego** innego terminu.
Teraz przepływ rezerwacji nie zmienia statusu egzemplarza. Status oznacza tylko techniczną dostępność:
**DOSTEPNY / W SERWISIE / WYCOFANY** (ustawia go admin), a zajętość terminu wynika wyłącznie z kolizji dat
(`ReservationRepository.existsOverlapping`).

## 3. Informacja zwrotna dla użytkownika

- `PATCH /api/reservations/{id}/reject` przyjmuje `{ "reason": "..." }` – powód odrzucenia.
- `GET /api/reservations/my/archive` – odrzucone i anulowane wnioski użytkownika z powodem.
- Panel „Decyzje w sprawie Twoich wnioskow” (zatwierdzenie – także gdy sprzęt od razu wydano –, odrzucenie,
  anulowanie przez admina), potwierdzane przyciskiem „OK, rozumiem” (zapamiętane w przeglądarce).
- Sekcja „Odrzucone i anulowane wnioski” w „Moich rezerwacjach”, odświeżanie list co 30 s.
- „Wydaj sprzet” w okienku zamiast `prompt()` (który w części przeglądarek nic nie robił).

## 4. Kalendarz zajętości przy rezerwacji

- `GET /api/equipment/{id}/booked-periods?from&to` – zajęte okresy egzemplarza (bez danych osobowych).
- W oknie rezerwacji kalendarz (2 miesiące, przy długoterminowej 3): wolne / wniosek oczekujący / zajęte /
  wybrany termin. Kolizja sprawdzana na bieżąco i blokuje „Potwierdz rezerwacje”.
  Przycisk „Sprawdz dostepnosc” usunięty (endpoint `/availability` dalej jest w API).

## 5. Katalog

- Filtr po kategorii obok wyszukiwarki.
- Sprzęt **WYCOFANY** widzi tylko administrator (filtrowanie w backendzie; zwykły użytkownik dostaje 404
  przy próbie pobrania go po id).
- Po wylogowaniu czyszczony jest cały stan poprzedniego konta (filtry, listy, okna, hasło w formularzu).

## 6. Pracownik: sprzęt specjalistyczny (F9) i rezerwacja długoterminowa (F10)

Pracownik = użytkownik z `clearance_level` co najmniej **ADVANCED** (zgodnie ze sprawozdaniem – odróżnia go poziom
uprawnień, nie osobna rola).

- **F9:** karta sprzętu pokazuje wymagany poziom (`EquipmentResponse.hazardRequiredLevel`); przy za niskim poziomie
  przycisk jest zablokowany z wyjaśnieniem. Backend sprawdzał uprawnienia już wcześniej.
- **F10:** zwykła rezerwacja – maks. **14 dni**; długoterminowa (semestralna / grantowa) – maks. **180 dni**,
  tylko Pracownik, wymagany cel/uzasadnienie. Reguły sprawdzane w `ReservationService` i na bieżąco w UI.
- Baza: kolumny **`long_term`** i **`purpose`** w `reservation` i `reservation_archive`,
  CHECK `NOT long_term OR purpose IS NOT NULL`.
- Oznaczenie „DLUGOTERMINOWA” i cel na listach wniosków i w historii.
- Dane startowe: konto Studenta (BASIC) i zasilacz 30 kV wymagający SPECIALIST – do pokazania różnicy uprawnień.

## 7. Historia wypożyczeń (cel C5)

- `GET /api/equipment/{id}/history` i `GET /api/users/{id}/history` (ADMIN) – pełna historia łącząca
  `reservation` (wnioski w toku i zrealizowane, z notatkami wydania/zwrotu) i `reservation_archive`
  (odrzucone i anulowane). Usunięty błędny `GET /api/reservations/{id}/history` (zwracał archiwum egzemplarza
  o numerze równym id rezerwacji i nie sprawdzał uprawnień).
- UI: przycisk „Historia egzemplarza” na karcie sprzętu i „Historia” przy użytkowniku – okno z podsumowaniem
  i znacznikiem PO TERMINIE.
- Zasada archiwum (bez zmian, decyzja zespołu): do `reservation_archive` trafiają tylko wnioski odrzucone
  i anulowane; zrealizowane zostają w `reservation` ze statusem RETURNED.

## 8. Panel administratora „Sprzet (Admin)” (F8)

Nowa zakładka (`AdminEquipmentPanel.tsx`):
- lista wszystkich egzemplarzy z filtrem, szybka zmiana statusu,
- nowy sprzęt (model + pierwszy egzemplarz), kolejny egzemplarz modelu, edycja (ostrzeżenie, że pola modelu
  dotyczą wszystkich jego egzemplarzy), usuwanie w okienku (dla sprzętu z historią – „Ustaw WYCOFANY”), historia,
- kategorie: dodawanie, zmiana nazwy, usuwanie pustej kategorii.

## 9. Raport przeterminowanych zwrotów (F11)

- `GET /api/reports/overdue?asOf=` (ADMIN): wypożyczenia ISSUED z `end_date` przed wskazanym dniem
  (domyślnie dziś), z liczbą dni po terminie, od najdłużej przeterminowanego. Nowe `ReportController`,
  `ReportService`, zapytanie `ReservationRepository.findOverdue`.
- Zakładka „Przeterminowane” (`OverdueReportPanel.tsx`): wybór dnia („Dzis”, „Za tydzien”), podsumowanie,
  e-mail użytkownika, historia sprzętu.
- `init.sql` zawiera dwa wydane wypożyczenia z datami względem dnia utworzenia bazy – jedno zawsze po terminie.

## 10. Bezpieczeństwo i błędy

- Błędy dochodzą do klienta z właściwym kodem i komunikatem (wcześniej każdy 400/404/409 był pustym 403):
  `/error` przepuszczany w `SecurityConfig` + `spring.web.error.include-message=always`
  (w Spring Boot 4 stara nazwa `server.error.include-message` nie działa).
- Kategorie: dodawać, zmieniać i usuwać może tylko ADMIN (wcześniej każdy zalogowany).

---

## Znane braki / do zrobienia

- `UserService.listUsers` i `getUserById` nie sprawdzają roli ADMIN.
- Endpointy opisane w sprawozdaniu jako publiczne (katalog, kategorie) wymagają tokenu; brak tokenu daje 403 zamiast 401.
- UI: filtr po statusie na liście wniosków admina, zmiana roli użytkownika, anulowanie przez `confirm()`
  zamiast okienka, admin nie ma przycisku „Anuluj”.
- Testy (etap 3) – jest tylko `contextLoads()`.
- Pełny `docker compose up` (baza + backend + frontend w kontenerach) nie był sprawdzany po tych zmianach.

