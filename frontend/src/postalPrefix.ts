export type PrefixStatus = 'CONFIRMED_PREFIX' | 'UNKNOWN_PREFIX' | 'INVALID_FORMAT' | 'FORMAT_UNCONFIRMED' | 'UNSUPPORTED_COUNTRY'
export type PrefixValidation = {country:string; prefix:string|null; status:PrefixStatus}

export function postalLookupSupported(country:string):boolean {
  return ['PT','ES','NL','IE','GB','MT'].includes(country.trim().toUpperCase())
}

// Validating a prefix does not prove that the full postcode exists, nor GLS coverage.
export function invalidPostalFormat(country:string, postalCode:string):boolean {
  const code=postalCode.trim()
  switch(country.trim().toUpperCase()) {
    case 'PT': return !/^(?:\d{7}|\d{4}-\d{3})$/.test(code)
    case 'ES': return !/^\d{5}$/.test(code)
    default: return false
  }
}

export function prefixMessage(result:PrefixValidation):string {
  switch(result.status) {
    case 'CONFIRMED_PREFIX': return `Prefixo ${result.prefix} encontrado na referência. Não confirma o código completo nem a cobertura GLS.`
    case 'UNKNOWN_PREFIX': return `Prefixo ${result.prefix} não encontrado na referência, que pode estar incompleta. Confirme o destino; isto não significa que seja inválido.`
    case 'INVALID_FORMAT': return result.country==='PT'?'Formato português: 1234-567 ou 1234567.':'Formato espanhol: 5 algarismos.'
    case 'FORMAT_UNCONFIRMED': return 'Não foi possível reconhecer o formato para consultar o prefixo. Confirme o código postal; isto não significa que seja inválido.'
    default: return ''
  }
}
