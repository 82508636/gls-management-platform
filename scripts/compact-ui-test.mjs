// Isolated browser style regression: no API calls or application data changes.
import { createRequire } from 'node:module'
import { readFileSync, readdirSync } from 'node:fs'
import assert from 'node:assert/strict'
const { chromium } = createRequire(new URL('../work/e2e-runtime/package.json', import.meta.url))('playwright')
const assets = new URL('../frontend/dist/assets/', import.meta.url)
const css = readdirSync(assets).filter(f => f.endsWith('.css')).map(f => readFileSync(new URL(f, assets), 'utf8')).join('\n')
const browser = await chromium.launch({ executablePath: 'C:/Program Files/Google/Chrome/Application/chrome.exe', headless: true })
try {
  const page = await browser.newPage()
  await page.setContent(`<style>${css}</style><header><button id="menu">Menu principal</button></header><main class="workspace-page"><button id="add" data-ui-action="create">Novo</button><button id="export" data-ui-action="export">Exportar CSV</button><button id="neutral" class="secondary">Editar</button><table><thead><tr><th>Designação</th></tr></thead><tbody><tr><td>Registo de teste</td></tr></tbody></table></main><dialog open><button id="modal">Guardar</button></dialog>`)
  for (const width of [1440, 390]) {
    await page.evaluate(() => {
      if (!document.querySelector('.collaborator-search')) {
        const form=document.createElement('form'); form.className='collaborator-search';
        form.innerHTML='<label>Pesquisar<input></label><label>Estado<select><option>Todos</option></select></label><button>Pesquisar</button>';
        document.querySelector('main').append(form);
      }
    })
    await page.setViewportSize({ width, height: 900 })
    const result = await page.evaluate(() => {
      const style = selector => { const s = getComputedStyle(document.querySelector(selector)); return { size:s.fontSize, weight:s.fontWeight, background:s.backgroundColor, color:s.color } }
      return Object.fromEntries(['#menu','#add','#export','#neutral','#modal','th','td'].map(s => [s,style(s)]))
    })
    assert.equal(result['#menu'].weight, '800', 'Main menu retains original styling')
    for (const id of ['#add','#export','#neutral','#modal']) { assert.equal(result[id].size, '12px'); assert.equal(result[id].weight, '400') }
    assert.equal(result['#add'].background, 'rgb(33, 135, 57)')
    assert.equal(result['#export'].background, 'rgb(17, 17, 17)')
    assert.equal(result['#export'].color, 'rgb(255, 255, 255)')
    assert.equal(result['#neutral'].background, 'rgb(255, 255, 255)')
    assert.equal(result.th.size, '11px'); assert.equal(result.td.size, '12px')
    const heights=await page.locator('.collaborator-search').evaluate(el=>Array.from(el.querySelectorAll('input,select,button'),n=>n.getBoundingClientRect().height));
    assert.deepEqual(heights,[28,28,28]);
    console.log(`PASS compact content styles and unchanged main menu at ${width}px`)
  }
} finally { await browser.close() }
