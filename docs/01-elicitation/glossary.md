# Glossary

> One English term per concept. The Spanish column is the wording used in the client meeting notes.
> Terms marked "removed" were dropped from scope and must not be used.

| English term | Spanish (source) | Definition | Source | Status |
|---|---|---|---|---|
| transaction | movimiento, registro | A recorded movement of money: income, expense or transfer. Debt records and confirmed planned payments are transactions too. | SRC L95, L125, L186, L194 | defined |
| income | ingreso | Transaction that adds money to one account. | SRC L99 | defined |
| expense | gasto | Transaction that takes money out of one account. | SRC L99 | defined |
| transfer | transferencia (entre cuentas) | Transaction that moves money between two different accounts of the same user, or between an account of the user and a joint account they are a member of. Never counted as income or expense. | SRC L109; DEC-035, DEC-105 | defined |
| cash advance | avance | Transfer from a credit card account to another account; it can be repaid in installments. | SRC L192; DEC-044 | defined |
| payment method | tipo de pago | How a transaction was paid: cash, bank transfer, debit card, credit card, mobile payment or web payment. | SRC L117; DEC-042 | defined |
| bank transfer | transferencia bancaria | A payment method. Never shortened to "transfer", which is a transaction type. | SRC L117 | defined |
| debit card | tarjeta débito | Card that spends the money of the savings, checking or general account it is linked to, which it always has. It has no balance of its own. | SRC L117; DEC-235, DEC-247, DEC-310 | defined |
| handling fee | cuota de manejo | What a bank charges for having a debit or credit card, used or not. | DEC-248 | defined |
| latest transaction (of an account) | último registro (de una cuenta) | The non-deleted transaction of an account with no newer transaction on that account. Only it can be fully edited or deleted. | SRC L125-128; DEC-002 | defined |
| soft delete | softdelete | Deletion that hides a record from balances, lists and statistics while keeping it stored. | DEC-003 | defined |
| unsynced transaction | registro no confirmado | Transaction recorded offline and not yet uploaded. | SRC L178; DEC-013 | defined |
| running balance | saldo en cada movimiento | The balance of a transaction's account right after that transaction. | SRC L64 | defined |
| account | cuenta | A place where the user keeps or owes money, with a type, a currency and a balance. | SRC L22-60 | defined |
| account type | tipo de cuenta | General, cash, checking, credit card, savings, bonus, insurance, investment, loan or mortgage. | SRC L47 | defined |
| checking account | cuenta corriente | Account type. | SRC L47 | defined |
| savings account | cuenta de ahorros | Account type; with the general account, the ones that can be linked to goals. | SRC L47; DEC-025, DEC-330 | defined |
| debt-type account | — | Credit card, loan or mortgage account; the only types allowed to have a negative balance. | DEC-001 | defined |
| balance | saldo | Amount of money in an account. Negative only for debt-type accounts. | SRC L14, L128 | defined |
| overall balance | saldo general | Sum of the balances of all accounts, in local currency. | SRC L130 | defined |
| initial balance | valor inicial | Balance an account starts with when created. | SRC L28 | defined |
| minimum balance alert | saldo bajo / saldo mínimo | Notification when an account balance reaches or falls below a threshold. | SRC L50-52; DEC-004 | defined |
| maximum balance alert | saldo máximo | Notification when an account balance reaches or exceeds a threshold; it does not cap the balance. | SRC L53; DEC-004 | defined |
| scheduled notification | notificación programada | Notification sent at the time the user chose for its type, in the user's time zone (planned payments, app usage reminder, warranties, debts). | DEC-085, DEC-086 | defined |
| event notification | notificación de evento | Notification sent when its fact happens, once per crossing of its condition (balance alerts, budgets, goals, sharing, unsynced transactions). | DEC-086 | defined |
| available credit | cupo disponible | Credit limit minus the current debt of a credit card account. | DEC-045 | defined |
| credit limit | cupo | Maximum debt allowed on a credit card account. | SRC L212; DEC-018 | defined |
| excluded from statistics | excluir de las estadísticas | Account setting that leaves the account out of every statistic. | SRC L56; DEC-035 | defined |
| interest rate | tasa de interés | Rate charged on a credit card, loan or mortgage, entered by the user. | SRC L192; DEC-044 | defined |
| rate type | tipo de tasa | How the interest rate is expressed: EA (effective annual), MV (monthly effective) or NAMV (nominal annual compounded monthly). | DEC-046 | defined |
| installment | cuota | One periodic payment of an installment plan. | SRC L192 | defined |
| installment plan | plan de cuotas | Schedule of installments generated for a credit card purchase, a cash advance, a loan or a mortgage. | DEC-046 | defined |
| constant-principal amortization | abono a capital constante | Each installment repays the same principal plus interest on the outstanding balance, so it goes down every month. Used on the credit cards that charge that way. | DEC-046, DEC-295 | defined |
| late interest | intereses de mora | What a bank charges for paying after the date. It does not raise the debt nor the interest expected. | DEC-303 | defined |
| minimum payment | pago mínimo | Everything a credit card asks for on its next payment date: installments, purchases in one, charges of the bank and what is overdue. | DEC-296 | defined |
| interest expected | intereses esperados | Interest of what is in 2 or more installments on a credit card when the minimum is always paid. | DEC-296 | defined |
| fixed-installment amortization | cuota fija (sistema francés) | Every installment has the same amount. Used for credit cards, loans and mortgages. | DEC-046, DEC-295 | defined |
| local currency | moneda local | Currency chosen at registration in which totals and statistics are shown; editable in settings. | SRC L88; DEC-008 | defined |
| exchange rate / inverse rate | tasa de cambio / tasa inversa | Conversion factor between a currency and the local currency, and its reciprocal. | SRC L34 | defined |
| category / subcategory | categoría / subcategoría | Two-level classification of income and expenses. | SRC L105-107, L279 | defined |
| category type | — | Income or expense; decides which transactions can use the category. | DEC-015 | defined |
| nature | naturaleza | Classification of spending: none, must, need, want. | SRC L280 | defined |
| tag | etiqueta | User-defined label with a name and a color; up to three per transaction. | SRC L114 | defined |
| counterparty | — | A person registered by the user; acts as payer on income and payee on expenses. | SRC L115 | defined |
| payer / payee | pagador / beneficiario | Counterparty of an income / of an expense. | SRC L115 | defined |
| debt | deuda | Money lent to or borrowed from someone, tracked until repaid. | SRC L186-193 | defined |
| lent / borrowed | presté / me prestaron | The two kinds of debt. | SRC L190 | defined |
| debt record | registro de deuda | Transaction that repays or increases a debt. | SRC L188 | defined |
| active / closed debt | deuda activa / cerrada | A debt with / without an outstanding amount. | SRC L187-189 | defined |
| due date | fecha de vencimiento | Date by which a debt should be repaid; can be extended. | SRC L191; DEC-036 | defined |
| receivables | dinero adeudado | Money others owe the user. | DEC-032 | defined |
| payables | dinero por pagar | Money the user owes. | DEC-032 | defined |
| planned payment | pago planificado | Expected income or expense, one-time or recurring, that becomes a transaction when confirmed. | SRC L229-260; DEC-021 | defined |
| occurrence | ocurrencia | One due date of a planned payment; pending, confirmed or skipped. | DEC-021, DEC-050 | defined |
| widget | widget | A piece of the app that the user places on the home screen of their phone. | DEC-239 | defined |
| advice | consejo | What the user's own figures suggest changing or keeping, with its reason. | DEC-238 | defined |
| small expense | gasto hormiga | Everyday expense recorded by hand whose amount does not exceed the limit of the user. | DEC-237 | defined |
| liquid balance | dinero disponible y en bolsillos | Balances of cash, checking, savings and general accounts. | DEC-053, DEC-310 |
| available money | dinero disponible | The liquid balance less what the pockets hold. | DEC-168, DEC-253, DEC-310 | defined |
| pocket | bolsillo | Money of an account set aside under a name; it is still in the account and is not available until it is taken out. | DEC-253 | defined |
| net worth | patrimonio | Assets minus liabilities. | DEC-052 | defined |
| recurrence | recurrencia | Repetition rule of a planned payment. | SRC L241-257 | defined |
| budget | presupuesto | Spending limit for a period, scoped by categories, accounts and tags. | SRC L136-160 | defined |
| goal | meta, objetivo | Savings target with an amount, a currency and a desired date. | SRC L162-172 | defined |
| amount already saved | ya ahorrado | Progress of a goal. | SRC L169; DEC-025 | defined |
| target amount | cantidad objetivo | Amount a goal aims to reach. | SRC L168 | defined |
| dashboard card | tarjeta (del inicio) | Summary block on the home; never called "card" alone, to avoid confusion with credit cards. | SRC L1, L9-10 | defined |
| statistics card | tarjeta (de estadísticas) | Summary block in the statistics area; can be added to the home. | SRC L195 | defined |
| gauge | velocímetro | Indicator showing the level of one financial measure. | SRC L123 | defined |
| spending breakdown | estructura de gastos | Expenses by category for a period, in local currency. | SRC L86-90 | defined |
| outlook | perspectiva | Statistics about upcoming planned payments and the forecast balance. | SRC L200-203 | defined |
| cash flow | flujo de caja | Income minus expenses for a period. | SRC L204-207 | defined |
| balance forecast | pronóstico de saldo | Expected balance at the end of the next period. | SRC L203 | defined |
| credit utilization | utilización de crédito | Debt on credit cards as a percentage of their credit limits. | SRC L212 | defined |
| debt-to-income ratio | relación deudas-ingresos | Recurring debt payments as a percentage of income. | SRC L214; DEC-026 | defined |
| gross amount (of an income) | monto bruto | Income before deductions; optional, the account receives the net amount. | DEC-026 | defined |
| reports | informes | Tabular summaries of income and expenses. | SRC L216-225 | defined |
| assets | activos | Statistics section about net worth: what the user owns minus what they owe. | SRC L195; DEC-016, DEC-052 | defined |
| shopping list / item | lista de compras / artículo | List of items with prices in one currency; can be shared. | SRC L264 | defined |
| warranty | garantía | Period, in months, during which a purchase is covered. | SRC L118, L265 | defined |
| group sharing | compartir en grupo | Groups of users who share chosen accounts, group budgets and split expenses. | SRC L266; DEC-016, DEC-057 | defined |
| hide amounts | ocultar cantidades | Setting that masks every amount shown, including shared images. | SRC L269; DEC-028 | defined |
| feminine / neutral theme | tema femenino / neutro | Visual theme options; neutral by default; icons have a version for each. | SRC L268; DEC-009 | defined |
| dark mode | modo oscuro | Dark color scheme; one of the three appearance modes. | SRC L267 | defined |
| appearance mode | modo de apariencia | Light, dark or automatic; automatic follows the device. | DEC-064 | defined |
| month start day | día inicial del mes | Day (1–31) on which every calendar month period starts. | SRC L428; DEC-022 | defined |
| number format | formato de número | Choice of thousands and decimal separators. | SRC L427; DEC-019 | defined |
| username | nombre de usuario | Unique handle generated at registration, used only to link users. | SRC L273; DEC-027 | defined |
| profile icon | icono de perfil | Avatar chosen from a set provided by the app. | SRC L180, L275 | defined |
| profile photo | foto de perfil | The user's only photo, shown instead of the profile icon. | DEC-061 | defined |
| icon catalog | catálogo de iconos | Icons included in the app, grouped by theme, offered for categories. | DEC-062 | defined |
| app lock | proteger la app | PIN or fingerprint required to open the app. | SRC L425 | defined |
| — | estado: conciliado / liquidado / no liquidado | Removed. | SRC L119; DEC-030 | removed |
| — | promesa de pago | Removed. | SRC L117; DEC-042 | removed |
| — | desconocido (filtro), ingreso desconocido | Removed. | SRC L82, L223; DEC-031, DEC-043 | removed |
| joint account | cuenta conjunta | Account in which several users, its members, record transactions; shared money lives only there. | DEC-104, DEC-105 | defined |
| shared thing | cosa compartida | Shopping list, group, joint account, shared goal or shared fixed expense: anything with an owner, members and invitations. | DEC-107 | defined |
| owner | dueño | The member who invites, removes members and changes a shared thing. | DEC-107 | defined |
| member | miembro | User who accepted an invitation to a shared thing (the owner is one too). | DEC-107 | defined |
| invitation | invitación | Offer to a friend to join a shared thing: pending, accepted, declined or cancelled. | DEC-107 | defined |
| — | evento de aprobación | Removed: outflows of joint accounts are not approved. | DEC-105, DEC-117 | removed |
| contribution | aporte | What a member put into a shared thing (BR-SHR-007). | DEC-105, DEC-112 | defined |
| friend | amigo | User linked to another by an accepted friend request. | DEC-108 | defined |
| friend request | solicitud de amistad | Request to become friends: pending until accepted, declined or cancelled. | DEC-108 | defined |
| block | bloquear | Cut every one-to-one contact with another user. | DEC-109 | defined |
| report | reportar | Tell the product owner about a user or a message, with a reason. | DEC-109 | defined |
| terms of use | términos de uso | Rules of the app and of what users share; they apply to everyone. | DEC-109, DEC-127, DEC-217 | defined |
| public profile | perfil visible | What other users see of a user: photo, names, username and personal streak. | DEC-108 | defined |
| activity | actividad | What happened in a shared thing: members joining and leaving, and outflows of a joint account. | DEC-217 | defined |
| deleted user | usuario eliminado | Author shown for what a user who deleted their profile or data left in shared things. | DEC-104, DEC-110 | defined |
| personal streak | racha personal | Consecutive days on which the user's app reached the server. | DEC-111 | defined |
| shared goal | meta compartida | Goal set on a joint account. | DEC-112 | defined |
| linked debt | deuda vinculada | Lent debt of a user joined to the borrowed debt of a friend. | DEC-113 | defined |
| shared fixed expense | gasto fijo compartido | Planned payment charged to a joint account and split among its members. | DEC-114 | defined |
