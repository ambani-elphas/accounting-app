const currency = (v) => `$${Number(v || 0).toFixed(2)}`;

const translations = {
  en: {
    "ui.forbidden": "Your account can view transactions but not change them.",
    "ui.title": "Zen Accounting App",
    "ui.transactions": "Transactions",
    "ui.income": "Income",
    "ui.expenses": "Expenses",
    "ui.balance": "Balance",
    "ui.add_transaction": "Add Transaction",
    "ui.description": "Description",
    "ui.category": "Category",
    "ui.amount": "Amount",
    "ui.save": "Save",
    "ui.recent_transactions": "Recent Transactions",
    "ui.latest": "(latest 5)",
    "ui.top_categories": "Top Categories",
    "ui.language": "Language",
  },
  es: {
    "ui.forbidden": "Tu cuenta puede ver las transacciones, pero no modificarlas.",
    "ui.title": "Zen Accounting App",
    "ui.transactions": "Transacciones",
    "ui.income": "Ingresos",
    "ui.expenses": "Gastos",
    "ui.balance": "Balance",
    "ui.add_transaction": "Añadir transacción",
    "ui.description": "Descripción",
    "ui.category": "Categoría",
    "ui.amount": "Importe",
    "ui.save": "Guardar",
    "ui.recent_transactions": "Transacciones recientes",
    "ui.latest": "(últimas 5)",
    "ui.top_categories": "Categorías principales",
    "ui.language": "Idioma",
  },
  fr: {
    "ui.forbidden": "Votre compte peut consulter les transactions, mais pas les modifier.",
    "ui.title": "Zen Accounting App",
    "ui.transactions": "Transactions",
    "ui.income": "Revenus",
    "ui.expenses": "Dépenses",
    "ui.balance": "Solde",
    "ui.add_transaction": "Ajouter une transaction",
    "ui.description": "Description",
    "ui.category": "Catégorie",
    "ui.amount": "Montant",
    "ui.save": "Enregistrer",
    "ui.recent_transactions": "Transactions récentes",
    "ui.latest": "(5 dernières)",
    "ui.top_categories": "Catégories principales",
    "ui.language": "Langue",
  },
};

let selectedLanguage = localStorage.getItem("language") || "en";

function applyTranslations() {
  const locale = translations[selectedLanguage] || translations.en;

  document.querySelectorAll("[data-i18n]").forEach((element) => {
    const key = element.getAttribute("data-i18n");
    if (locale[key]) {
      element.textContent = locale[key];
    }
  });

  document.querySelectorAll("[data-i18n-placeholder]").forEach((element) => {
    const key = element.getAttribute("data-i18n-placeholder");
    if (locale[key]) {
      element.setAttribute("placeholder", locale[key]);
    }
  });

  document.documentElement.lang = selectedLanguage;
  document.title = locale["ui.title"];
}

// Spring Security puts the CSRF token in the XSRF-TOKEN cookie. Every request that
// changes data must send it back in the X-XSRF-TOKEN header, or the server answers 403.
function csrfToken() {
  const match = document.cookie.match(/(?:^|;\s*)XSRF-TOKEN=([^;]+)/);
  return match ? decodeURIComponent(match[1]) : null;
}

async function apiFetch(path, options = {}) {
  const method = (options.method || "GET").toUpperCase();
  const headers = {
    ...(options.headers || {}),
    "Accept-Language": selectedLanguage,
  };
  const token = csrfToken();
  if (method !== "GET" && method !== "HEAD" && token) {
    headers["X-XSRF-TOKEN"] = token;
  }
  return fetch(path, { ...options, headers, credentials: "same-origin" });
}

async function refreshDashboard() {
  const response = await apiFetch('/api/transactions/dashboard');
  const dashboard = await response.json();

  document.getElementById('count').textContent = dashboard.transactionCount;
  document.getElementById('income').textContent = currency(dashboard.income);
  document.getElementById('expenses').textContent = currency(dashboard.expenses);
  document.getElementById('balance').textContent = currency(dashboard.balance);

  renderRows(
    document.getElementById('transactions-body'),
    dashboard.recentTransactions.map((tx) => [tx.description, tx.category, tx.type, currency(tx.amount)]),
  );

  renderRows(
    document.getElementById('categories-body'),
    dashboard.topCategories.map((c) => [c.category, currency(c.income), currency(c.expenses), currency(c.balance)]),
  );
}

// Replaces the rows of a table body. Every value is written with textContent,
// so user input such as "<img src=x onerror=...>" is shown as text, never parsed as HTML.
function renderRows(tbody, rows) {
  const fragment = document.createDocumentFragment();
  for (const values of rows) {
    const row = document.createElement('tr');
    for (const value of values) {
      const cell = document.createElement('td');
      cell.textContent = value ?? '';
      row.appendChild(cell);
    }
    fragment.appendChild(row);
  }
  tbody.replaceChildren(fragment);
}

// 403 means the signed-in user may only read (the viewer role), or the CSRF token was missing.
async function errorMessage(response) {
  if (response.status === 403) {
    return (translations[selectedLanguage] || translations.en)["ui.forbidden"];
  }
  try {
    const error = await response.json();
    return error.message;
  } catch {
    return `${response.status} ${response.statusText}`;
  }
}

async function submitTransaction(event) {
  event.preventDefault();
  const form = event.target;
  const message = document.getElementById('form-message');
  message.textContent = '';

  const payload = {
    description: form.description.value,
    category: form.category.value,
    amount: Number(form.amount.value),
    type: form.type.value,
  };

  const response = await apiFetch('/api/transactions', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(payload),
  });

  if (!response.ok) {
    message.textContent = await errorMessage(response);
    return;
  }

  form.reset();
  await refreshDashboard();
}

function handleLanguageChange(event) {
  selectedLanguage = event.target.value;
  localStorage.setItem("language", selectedLanguage);
  applyTranslations();
  refreshDashboard();
}

const languageSelect = document.getElementById('language-select');
languageSelect.value = selectedLanguage;
languageSelect.addEventListener('change', handleLanguageChange);

document.getElementById('transaction-form').addEventListener('submit', submitTransaction);
applyTranslations();
refreshDashboard();
