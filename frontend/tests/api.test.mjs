import test from 'node:test'
import assert from 'node:assert/strict'
import {readFile} from 'node:fs/promises'
import ts from 'typescript'

// Exercise the actual browser API module, using an isolated module instance and a fake transport.
async function moduleUnderTest(){
  const source=await readFile(new URL('../src/api.ts',import.meta.url),'utf8')
  const compiled=ts.transpileModule(source,{compilerOptions:{module:ts.ModuleKind.ESNext,target:ts.ScriptTarget.ES2022}}).outputText
  return import('data:text/javascript;base64,'+Buffer.from(compiled+'\n// '+Math.random()).toString('base64'))
}
function response(status,body,headers={}){return new Response(JSON.stringify(body),{status,headers:{'Content-Type':'application/json',...headers}})}

test('login rotation fetches a new CSRF token before the next write',async t=>{
  const calls=[]
  t.mock.method(globalThis,'fetch',async(path,options)=>{
    calls.push({path,options})
    if(path==='/api/auth/csrf')return response(200,{data:{token:calls.length===1?'before-login':'after-login'}})
    return response(200,{data:{ok:true}})
  })
  const {api}=await moduleUnderTest()
  await api('/auth/login','POST',{username:'fixture',password:'fixture'})
  assert.equal(calls.length,2)
  await api('/auth/password','PUT',{oldPassword:'fixture',newPassword:'fixture-new'})
  assert.deepEqual(calls.map(c=>c.path),['/api/auth/csrf','/api/auth/login','/api/auth/csrf','/api/auth/password'])
  assert.equal(calls[1].options.headers['X-CSRF-TOKEN'],'before-login')
  assert.equal(calls[3].options.headers['X-CSRF-TOKEN'],'after-login')
})
test('CSRF overload preserves the typed retry response and never submits the password',async t=>{
  const calls=[]
  t.mock.method(globalThis,'fetch',async path=>{calls.push(path);return response(503,{code:'SERVER_BUSY',message:'稍候重试'},{'Retry-After':'3'})})
  const {api,ApiError}=await moduleUnderTest()
  await assert.rejects(api('/auth/login','POST',{username:'fixture',password:'fixture'}),e=>e instanceof ApiError&&e.status===503&&e.retryAfter===3)
  assert.deepEqual(calls,['/api/auth/csrf'])
})
test('overloaded business writes are never replayed automatically',async t=>{
  let writes=0
  t.mock.method(globalThis,'fetch',async path=>{
    if(path==='/api/auth/csrf')return response(200,{data:{token:'fixture-token'}})
    writes++;return response(503,{code:'SERVER_BUSY',message:'稍候重试'},{'Retry-After':'3'})
  })
  const {api,ApiError}=await moduleUnderTest()
  await assert.rejects(api('/student/enrollments','POST',{offeringId:'1'}),e=>e instanceof ApiError&&e.status===503)
  assert.equal(writes,1)
})
