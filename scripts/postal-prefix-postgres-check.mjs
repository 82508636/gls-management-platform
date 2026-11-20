// Execute only against the verified ephemeral test stack; no work data is read.
import {assertTestIsolation} from './assert-test-isolation.mjs'
import {execFileSync} from 'node:child_process'
import {readFileSync} from 'node:fs'
import {fileURLToPath} from 'node:url'
import assert from 'node:assert/strict'

assertTestIsolation()
const root=fileURLToPath(new URL('../',import.meta.url))
const source=readFileSync(new URL('../services/catalog-service/src/main/java/pt/glsmanagement/platform/billing/PostalCodeDirectory.java',import.meta.url),'utf8')
function actualQuery(fragment) {
  const lines=source.split(/\r?\n/).filter(line=>line.includes('"SELECT EXISTS')&&line.includes(fragment))
  assert.equal(lines.length,1,`A consulta de produção ${fragment} mudou; atualize o teste.`)
  const matched=lines[0].match(/"(SELECT EXISTS .*?)"/)
  assert.ok(matched,`Não foi possível extrair ${fragment}.`)
  let index=0
  return matched[1].replace(/\?/g,()=>`$${++index}`)
}
const iberian=actualQuery('country=? AND postal_code>=?')
const regional=actualQuery('region<>?')
const european=actualQuery('european_postal_reference WHERE country=? AND postal_code=?')
// Temp tables deliberately shadow the real tables on this connection. ROLLBACK
// removes all fixtures, including when this test succeeds; failures terminate psql.
const sql=`BEGIN;
CREATE TEMP TABLE postal_code_reference(country text, region text, postal_code text) ON COMMIT DROP;
CREATE TEMP TABLE european_postal_reference(country text, postal_code text) ON COMMIT DROP;
INSERT INTO postal_code_reference VALUES ('PT','CONTINENTAL','4820-001'),('PT','ISLANDS','9000-001'),('ES','CONTINENTAL','28001'),('ES','EXTRAMARITIME','35001');
INSERT INTO european_postal_reference VALUES ('NL','1011'),('IE','D6W'),('GB','SW1A'),('MT','VLT');
PREPARE prefix(text,text,text) AS ${iberian};
PREPARE region(text,text,text,text,text,text,text,text) AS ${regional};
PREPARE europe(text,text) AS ${european};
EXECUTE prefix('PT','4820','4820:');
EXECUTE prefix('PT','9999','9999:');
EXECUTE prefix('ES','28','28:');
EXECUTE region('PT','CONTINENTAL','4820','4820:','PT','CONTINENTAL','4820','4820:');
EXECUTE region('PT','ISLANDS','4820','4820:','PT','ISLANDS','4820','4820:');
EXECUTE region('ES','EXTRAMARITIME','35','35:','ES','EXTRAMARITIME','35','35:');
INSERT INTO postal_code_reference VALUES ('PT','ISLANDS','4820-002');
EXECUTE region('PT','CONTINENTAL','4820','4820:','PT','CONTINENTAL','4820','4820:');
EXECUTE europe('NL','1011'); EXECUTE europe('IE','D6W'); EXECUTE europe('GB','SW1A'); EXECUTE europe('MT','VLT'); EXECUTE europe('MT','ZZZ');
ROLLBACK;`
const output=execFileSync('docker',['compose','-f','compose.yaml','-f','compose.test.yaml','exec','-T','catalog-postgres','psql','-X','-q','-t','-A','-v','ON_ERROR_STOP=1','-U','catalog','-d','catalog'],{cwd:root,input:sql,encoding:'utf8',stdio:['pipe','pipe','pipe'],timeout:60000})
const values=output.trim().split(/\s+/)
assert.deepEqual(values,['t','f','t','t','f','t','f','t','t','t','t','f'])
console.log('PASS PostgreSQL isolado: prefixos PT/ES, regiões, conflito, NL/IE/GB/MT e desconhecidos. Nenhuma fixture persistida.')
