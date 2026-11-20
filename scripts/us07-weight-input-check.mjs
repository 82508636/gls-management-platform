import assert from 'node:assert/strict'
import {readFileSync} from 'node:fs'
import {stripTypeScriptTypes} from 'node:module'
const source=stripTypeScriptTypes(readFileSync(new URL('../frontend/src/shipmentWeight.ts',import.meta.url),'utf8'),{mode:'transform'})
const {cargoInput}=await import('data:text/javascript;base64,'+Buffer.from(source).toString('base64'))
const empty={id:1,quantity:'1',packaging:'',description:'',length:'',width:'',height:'',weight:''}
assert.equal(cargoInput([empty]),null)
const example={...empty,weight:'1',length:'42',width:'30',height:'6'}
assert.equal(cargoInput([example]).actualWeightKg,'1')
assert.equal(cargoInput([{...example,quantity:'2'}]).parcelCount,2)
assert.equal(cargoInput([{...empty,quantity:'3',weight:'0.1'}]).actualWeightKg,'0.3')
assert.equal(cargoInput([{...empty,weight:'0.000000000001'}]).actualWeightKg,'0.000000000001')
assert.equal(cargoInput([{...empty,weight:'0.2'},{...empty,id:2,weight:'0.1'}]).actualWeightKg,'0.3')
for(const row of [{...example,quantity:'1.5'},{...example,weight:'-1'},{...example,height:''},{...example,length:'0'}])assert.throws(()=>cargoInput([row]))
console.log('PASS exact cargo totals, quantities, fractional-quantity rejection, invalid dimensions and no invented weight')
