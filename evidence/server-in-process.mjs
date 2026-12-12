/** Local test transport. Executes the app's own request listeners without a TCP socket.
 * No network access. Test file assertions, stores, crypto and handlers remain unchanged.
 * This cannot check TCP binding, TLS, a deployed reverse proxy or public uptime.
 */
import { Server } from 'node:http'
import { Readable } from 'node:stream'
const instances=new Map()
let seq=12000
Server.prototype.listen=function(port,host,ready){
  if(host!=='127.0.0.1'||port!==0) throw Error('only the in-memory fixture is supported')
  const id=++seq
  instances.set(id,this)
  this.address=()=>({port:id,address:host,family:'IPv4'})
  this.close=cb=>{instances.delete(id);queueMicrotask(cb);return this}
  queueMicrotask(ready)
  return this
}
globalThis.fetch=async (target,init={})=>{
  const u=new URL(target)
  if(u.hostname!=='127.0.0.1'||!instances.has(+u.port))throw Error('No network or upstream calls from this transport')
  const listener=instances.get(+u.port)
  const input=Readable.from(init.body===undefined?[]:[Buffer.from(init.body)])
  Object.assign(input,{headers:Object.fromEntries(new Headers(init.headers)),method:init.method||'GET',url:u.pathname+u.search,socket:{remoteAddress:u.hostname}})
  return new Promise((resolve,reject)=>{
    const headers=new Headers()
    const output={
      statusCode:200,headersSent:false,writableEnded:false,
      setHeader(k,v){headers.set(k,String(v)); return this},
      writeHead(code,extra){this.statusCode=code;for(const [k,v] of Object.entries(extra||{}))this.setHeader(k,v);this.headersSent=true;return this},
      end(b){this.writableEnded=true;resolve(new Response(b,{status:this.statusCode,headers}))},
      destroy:reject
    }
    if(!listener.emit('request',input,output))reject(Error('no listener'))
  })
}
