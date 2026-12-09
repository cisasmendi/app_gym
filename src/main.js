import { mount } from 'svelte'
import App from './App.svelte'
import './app.css'
import { setLang } from './lib/openGym/i18n.js'

const saved = localStorage.getItem('nuevo_pagina.lang')
await setLang(saved === 'en' ? 'en' : 'es')

mount(App, { target: document.getElementById('app') })
