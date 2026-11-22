# UniEquip

System wypożyczania sprzętu uczelnianego – projekt z przedmiotu Internetowe Bazy Danych.
Katalog sprzętu, wnioski o wypożyczenie z kontrolą kolizji terminów, zatwierdzanie i odrzucanie wniosków przez
administratora, wydanie i zwrot sprzętu ze stanem technicznym, historia wypożyczeń oraz raport przeterminowanych zwrotów.

Opis zmian od poprzedniego commita: [ZMIANY.md](ZMIANY.md).

## Technologie

| Warstwa  | Technologia |
|----------|-------------|
| Baza     | PostgreSQL 16 (Docker), schemat i dane startowe w `db/init.sql` |
| Backend  | Spring Boot 4.1, Java 25, Maven (`mvnw`), Spring Security + JWT, Spring Data JPA |
| API      | contract-first: `backend/src/main/resources/openapi/openapi.yaml` → openapi-generator |
| Frontend | React + TypeScript + Vite |

## Wymagania

- Docker Desktop (baza danych)
- JDK 25
- Node.js (frontend)

## Uruchomienie (tryb deweloperski)

Wszystkie polecenia z katalogu `InternetoweBazyDanych`. Każdy krok w osobnym terminalu (poza bazą uruchamianą w tle).

**1. Baza danych** (port 5433, dane logowania w `.env`):
```powershell
docker compose up -d postgres
```

**2. Backend** (port 8080):
```powershell
cd backend; .\mvnw.cmd clean spring-boot:run
```
Zawsze z `clean` – bez tego w `target/` zostają stare klasy i aplikacja potrafi się wywrócić (`ClassNotFoundException`).

**3. Frontend** (http://localhost:3000):
```powershell
cd frontend; npm install; npm run dev
```

Swagger (dokumentacja i testowanie API): http://localhost:8080/swagger-ui.html.
Token JWT: `POST /api/auth/login` → przycisk **Authorize** → wkleić sam token (bez słowa `Bearer`).

### Reset bazy

Schemat jest sprawdzany przy starcie backendu (`ddl-auto=validate`), a `init.sql` wykonuje się tylko przy tworzeniu
pustej bazy. Po każdej zmianie `db/init.sql` (albo żeby wrócić do danych startowych):
```powershell
docker compose down -v
docker compose up -d postgres
```
`down -v` usuwa wszystkie dane w bazie. Potem trzeba ponownie uruchomić backend.

## Konta testowe

Hasło do wszystkich: `password123` (na ekranie logowania są przyciski szybkiego logowania).

| Konto | Rola | Poziom uprawnień | Kim jest |
|-------|------|------------------|----------|
| `admin@example.com`   | ADMIN | SPECIALIST | administrator / pracownik wypożyczalni |
| `user@example.com`    | USER  | ADVANCED   | Jan Kowalski – **Pracownik** |
| `student@example.com` | USER  | BASIC      | Anna Nowak – **Student** |

Pracownik = użytkownik z poziomem uprawnień co najmniej ADVANCED: może wypożyczać sprzęt specjalistyczny
z odpowiednią klasą i składać rezerwacje długoterminowe.

## Dane startowe

- Sprzęt: 2 laptopy Dell XPS (jeden model, dwa egzemplarze), laser He-Ne (wymaga ADVANCED),
  zasilacz wysokonapięciowy 30 kV (wymaga SPECIALIST).
- Dwa wydane wypożyczenia z datami liczonymi względem dnia utworzenia bazy, żeby raport przeterminowanych zwrotów
  zawsze miał co pokazać:
  - Jan – laptop `INV-2024-0001`, termin zwrotu minął 5 dni temu (**po terminie**),
  - Anna – laptop `INV-2024-0003`, zwrot za 3 dni (widać go w raporcie po wybraniu „Za tydzien”).

## Najważniejsze reguły

- Kolizje terminów liczone z rezerwacji PENDING / APPROVED / ISSUED; status egzemplarza oznacza tylko, czy sprzęt
  w ogóle można wypożyczać (DOSTEPNY / W SERWISIE / WYCOFANY – wycofany widzi tylko administrator).
- Zwykła rezerwacja trwa najwyżej 14 dni, długoterminowa (tylko Pracownik, wymagany cel) – najwyżej 180 dni.
- Wnioski odrzucone i anulowane trafiają do `reservation_archive` z powodem; zrealizowane wypożyczenia zostają
  w `reservation` ze statusem RETURNED. Historia egzemplarza / użytkownika łączy obie tabele.

## Struktura repozytorium

```
backend/    Spring Boot: controllers (implementują interfejsy wygenerowane z openapi.yaml), services,
            repositories, entities, security (JWT)
frontend/   React: App.tsx (główny widok), AvailabilityCalendar.tsx, AdminEquipmentPanel.tsx,
            OverdueReportPanel.tsx, api.ts (klient REST), types.ts, labels.ts
db/         init.sql – schemat bazy i dane startowe
```

### Dodawanie endpointu (contract-first)

1. Opisać endpoint w `backend/src/main/resources/openapi/openapi.yaml` (nowy tag = nowy interfejs `XxxApi`).
2. `mvnw clean compile` – generator tworzy interfejs w `com.backend.api.controllers` i DTO w `com.backend.api.model`.
3. Kontroler w `com.backend.controllers` implementuje wygenerowany interfejs.

### Konwencje

- Błędy: `ResponseStatusException` z kodem i komunikatem (klient dostaje go w polu `message`).
- Teksty w UI bez polskich znaków, zamiast `prompt()` / `confirm()` – okienka (modal).
- Pliki `.java`, `.ts`, `.tsx`, `.css` mają końce linii CRLF.
