<script>
  import { onMount } from 'svelte'
  import MuscleExplorer from './MuscleExplorer.svelte'
  import { catalogState, ensureCatalog } from '../lib/catalog/index.js'
  import { setLang, langChange, t } from '../lib/openGym/i18n.js'
  import { loadInventory } from '../lib/stores/inventory.js'
  import { auth } from '../lib/stores/auth.js'

  let { initial = null, allowLang = false, allowFigure = true } = $props()

  let body = $state('male')
  let lang = $state((typeof localStorage !== 'undefined' && localStorage.getItem('nuevo_pagina.lang')) || 'es')
  let actionError = $state('')

  onMount(() => {
    ensureCatalog().catch(() => {})
    if ($auth.activeGymId) loadInventory($auth.activeGymId).catch(() => {})
  })

  async function changeLang (next) {
    actionError = ''
    lang = next
    try {
      await setLang(next)
    } catch (error) {
      actionError = error?.message || 'No se pudo cambiar el idioma.'
    }
  }
</script>

{#if allowLang || allowFigure}
  <div class="hdr-actions explorer-actions">
    {#if allowLang}
      <select class="lang input" value={lang} aria-label={t('Language')} onchange={event => changeLang(event.currentTarget.value)}>
        <option value="es">Español</option>
        <option value="en">English</option>
      </select>
    {/if}
    {#if allowFigure}
      <div class="seg body-toggle" role="group" aria-label={t('Body figure')}>
        <button type="button" class:on={body === 'male'} onclick={() => { body = 'male' }}>{t('Male')}</button>
        <button type="button" class:on={body === 'female'} onclick={() => { body = 'female' }}>{t('Female')}</button>
      </div>
    {/if}
  </div>
{/if}

{#if actionError}<div class="alert error">{actionError}</div>{/if}

{#if $catalogState.ready}
  {#if $catalogState.offline}
    <div class="alert warn">Sin conexión: usando el catálogo guardado en el dispositivo.</div>
  {/if}
  {#key $langChange}
    <MuscleExplorer {body} {initial} />
  {/key}
{:else if $catalogState.error}
  <div class="alert error" style="margin-top:12px">
    {$catalogState.error}
    <button class="btn sm" type="button" style="margin-left:8px" onclick={() => ensureCatalog({ force: true }).catch(() => {})}>Reintentar</button>
  </div>
{:else}
  <div class="empty">
    <div class="ico">⏳</div>
    Cargando catálogo{$catalogState.loaded ? ` (${$catalogState.loaded.toLocaleString('es-AR')}${$catalogState.total ? ' / ' + $catalogState.total.toLocaleString('es-AR') : ''})` : '…'}
  </div>
{/if}
