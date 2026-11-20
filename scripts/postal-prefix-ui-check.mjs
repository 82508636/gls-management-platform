import assert from 'node:assert/strict'
import {readFileSync} from 'node:fs'
import {stripTypeScriptTypes} from 'node:module'
const source=stripTypeScriptTypes(readFileSync(new URL('../frontend/src/postalPrefix.ts',import.meta.url),'utf8'),{mode:'transform'})
const {invalidPostalFormat,postalLookupSupported,prefixMessage}=await import('data:text/javascript;base64,'+Buffer.from(source).toString('base64'))
for(const code of ['4820-250','4820250',' 4820-250 '])assert.equal(invalidPostalFormat('pt',code),false)
for(const code of ['4820','4820-25','4820 250','4820--250','ABCDE'])assert.equal(invalidPostalFormat('PT',code),true)
assert.equal(invalidPostalFormat('ES','28001'),false)
for(const code of ['2800','28001-123','AB123'])assert.equal(invalidPostalFormat('ES',code),true)
assert.equal(invalidPostalFormat('GB','SW1A 1AA'),false)
for(const country of ['PT','ES','GB','NL','IE','MT']) assert.equal(postalLookupSupported(country),true)
assert.equal(postalLookupSupported('DE'),false)
for(const country of ['GB','NL','IE','MT']) assert.equal(invalidPostalFormat(country,'formato-especial'),false)
assert.match(prefixMessage({country:'PT',prefix:'4820',status:'CONFIRMED_PREFIX'}),/não confirma.*GLS/i)
assert.match(prefixMessage({country:'PT',prefix:'9999',status:'UNKNOWN_PREFIX'}),/não significa que seja inválido/)
assert.match(prefixMessage({country:'PT',prefix:null,status:'INVALID_FORMAT'}),/1234-567/)
assert.match(prefixMessage({country:'MT',prefix:null,status:'FORMAT_UNCONFIRMED'}),/não significa que seja inválido/)
assert.equal(prefixMessage({country:'GB',prefix:null,status:'UNSUPPORTED_COUNTRY'}),'')
console.log('PASS formatos PT/ES e mensagens de prefixo, desconhecidos e países não suportados')
