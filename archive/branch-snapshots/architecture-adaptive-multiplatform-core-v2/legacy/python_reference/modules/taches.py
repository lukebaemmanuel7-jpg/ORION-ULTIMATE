"""Gestion locale de tâches et rappels ORION. Aucune exécution de shell arbitraire."""
import sqlite3
from pathlib import Path
from datetime import datetime, timezone

BASE = Path(__file__).resolve().parents[1]
DB = BASE / 'data' / 'orion_tasks.db'
DB.parent.mkdir(parents=True, exist_ok=True)


def _db():
    db = sqlite3.connect(DB, timeout=15)
    db.row_factory = sqlite3.Row
    return db


def initialiser():
    with _db() as db:
        db.execute('''CREATE TABLE IF NOT EXISTS tasks (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            title TEXT NOT NULL,
            details TEXT NOT NULL DEFAULT '',
            due_at TEXT,
            status TEXT NOT NULL DEFAULT 'pending',
            created_at TEXT NOT NULL,
            notified_at TEXT
        )''')
        db.execute('CREATE INDEX IF NOT EXISTS idx_tasks_status_due ON tasks(status, due_at)')


def creer(titre, details='', echeance=None):
    titre = str(titre).strip()
    details = str(details).strip()
    if not titre or len(titre) > 180 or len(details) > 2000:
        raise ValueError('Titre obligatoire (180 caractères maximum) et détails limités à 2000 caractères.')
    due = None
    if echeance:
        try:
            dt = datetime.fromisoformat(str(echeance).replace('Z', '+00:00'))
        except ValueError as exc:
            raise ValueError('Échéance invalide. Utilise ISO 8601, par exemple 2026-11-06T09:00:00+01:00.') from exc
        if dt.tzinfo is None:
            raise ValueError('L’échéance doit inclure son fuseau horaire.')
        due = dt.astimezone(timezone.utc).isoformat()
    with _db() as db:
        cur = db.execute('INSERT INTO tasks(title, details, due_at, created_at) VALUES(?,?,?,?)',
                         (titre, details, due, datetime.now(timezone.utc).isoformat()))
        return dict(db.execute('SELECT * FROM tasks WHERE id=?', (cur.lastrowid,)).fetchone())


def lister(inclure_terminees=False):
    with _db() as db:
        sql = 'SELECT * FROM tasks' + ('' if inclure_terminees else " WHERE status='pending'") + ' ORDER BY CASE WHEN due_at IS NULL THEN 1 ELSE 0 END, due_at, id'
        return [dict(r) for r in db.execute(sql).fetchall()]


def terminer(identifiant):
    with _db() as db:
        cur = db.execute("UPDATE tasks SET status='completed' WHERE id=? AND status='pending'", (int(identifiant),))
        return cur.rowcount == 1


def annuler(identifiant):
    with _db() as db:
        cur = db.execute("UPDATE tasks SET status='cancelled' WHERE id=? AND status='pending'", (int(identifiant),))
        return cur.rowcount == 1


def rappels_a_notifier():
    now = datetime.now(timezone.utc).isoformat()
    with _db() as db:
        rows = db.execute("SELECT * FROM tasks WHERE status='pending' AND due_at IS NOT NULL AND due_at<=? AND notified_at IS NULL", (now,)).fetchall()
        if rows:
            db.executemany('UPDATE tasks SET notified_at=? WHERE id=?', [(now, r['id']) for r in rows])
        return [dict(r) for r in rows]


initialiser()
