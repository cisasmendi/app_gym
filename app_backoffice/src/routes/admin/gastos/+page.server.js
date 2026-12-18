import { fail } from '@sveltejs/kit'
import { requireRole } from '#lib/server/auth.js'
import {
  listExpenses, expenseCategories, createExpense, createCategory,
  listRecurringExpenses, createRecurringExpense, generateRecurringExpenses,
  pendingRecurringExpenses, uploadGymMedia, expenseTotal, todayISO, isDate,
} from '#lib/server/gym.js'

export async function load (event) {
  requireRole(event, ['admin'])
  const today = todayISO()
  const from = isDate(event.url.searchParams.get('from')) ? event.url.searchParams.get('from') : today.slice(0, 7) + '-01'
  const to = isDate(event.url.searchParams.get('to')) ? event.url.searchParams.get('to') : today
  const [expenses, total, categories, recurring, pending] = await Promise.all([
    listExpenses({ from, to }),
    expenseTotal({ from, to }),
    expenseCategories(),
    listRecurringExpenses(),
    pendingRecurringExpenses(),
  ])
  return { from, to, today, expenses, total, categories, recurring, pending }
}

export const actions = {
  create: async event => {
    const user = requireRole(event, ['admin'])
    const data = await event.request.formData()
    let invoiceAssetId = null
    const file = data.get('invoice')
    if (file && typeof file !== 'string' && file.size > 0) {
      const uploaded = await uploadGymMedia(file, 'invoice')
      if (uploaded.error) return fail(400, { error: uploaded.error })
      invoiceAssetId = uploaded.id
    }
    const result = await createExpense({
      category_id: Number(data.get('category_id')) || null,
      description: String(data.get('description') || ''),
      amount: String(data.get('amount') || ''),
      supplier: String(data.get('supplier') || '').trim() || null,
      method: String(data.get('method') || '').trim() || null,
      expense_date: String(data.get('expense_date') || ''),
      invoice_asset_id: invoiceAssetId,
    }, user.id)
    if (result.error) return fail(400, { error: result.error })
    return { message: 'Gasto registrado.' }
  },

  category: async event => {
    const user = requireRole(event, ['admin'])
    const data = await event.request.formData()
    const result = await createCategory(String(data.get('name') || ''), user.id)
    if (result.error) return fail(400, { error: result.error })
    return { message: 'Categoría creada.' }
  },

  recurring: async event => {
    const user = requireRole(event, ['admin'])
    const data = await event.request.formData()
    const result = await createRecurringExpense({
      category_id: Number(data.get('category_id')) || null,
      description: String(data.get('description') || ''),
      amount: String(data.get('amount') || ''),
      supplier: String(data.get('supplier') || '').trim() || null,
      method: String(data.get('method') || '').trim() || null,
      day_of_month: Number(data.get('day_of_month')) || 1,
    }, user.id)
    if (result.error) return fail(400, { error: result.error })
    return { message: 'Gasto recurrente creado.' }
  },

  generate: async event => {
    const user = requireRole(event, ['admin'])
    const result = await generateRecurringExpenses(user.id)
    if (result.error) return fail(400, { error: result.error })
    return { message: result.created ? `${result.created} gasto(s) recurrente(s) generado(s) para este mes.` : 'No había gastos recurrentes pendientes de generar.' }
  },
}
