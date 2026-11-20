import {useSyncExternalStore} from 'react'
import {recoveryCount,subscribeRecovery} from './readRecovery'
export function ReadRecoveryNotice(){
 const count=useSyncExternalStore(subscribeRecovery,recoveryCount)
 return count>0?<div role="status" className="read-recovery-notice">Ligação temporariamente indisponível. A recuperar automaticamente… Os dados já apresentados podem estar desatualizados.</div>:null
}
