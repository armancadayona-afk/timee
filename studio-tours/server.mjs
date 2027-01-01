import http from 'node:http';
const origins=['https://bostonrental-web-studio.onrender.com','https://topapps.site','https://bostonrental-web-studio.arman-cadayona.chatgpt.site'];
const cache=new Map(),rates=new Map();
setInterval(()=>rates.clear(),60000).unref();
function parsePage(html,q){
 const m=html.match(/(?:var\s+ytInitialData|window\["ytInitialData"\])\s*=\s*(\{.+?\})\s*;?\s*<\/script>/s);
 if(!m)throw Error('Page unavailable');
 const data=JSON.parse(m[1]),videos=new Map();let count=null;
 function walk(o,head){
 if(!o||typeof o!=='object')return;
 for(const [k,v] of Object.entries(o)){
 if(!head&&v&&['videoRenderer','gridVideoRenderer','reelItemRenderer','lockupViewModel'].includes(k)){
 const id=v.videoId||v.contentId,t=v.title||v.headline||v.metadata?.lockupMetadataViewModel?.title;
 const title=typeof t==='string'?t:t?.simpleText||t?.content||t?.runs?.map(r=>r.text).join('');
 if(/^[\w-]{11}$/.test(id)&&typeof title==='string'&&title)videos.set(id,title);
 }
 if(head&&typeof v==='string'&&['text','content','simpleText','label'].includes(k)){
 const match=v.match(/^\s*([\d.,]+\s*[KMB]?)\s+videos?\s*$/i);if(match)count=match[1].trim();
 }
 walk(v,head);
 }}
 walk(data.header,true);
 let found=false;
 if(q)for(const t of data.contents?.twoColumnBrowseResultsRenderer?.tabs||[]){
 const view=t.expandableTabRenderer||(/^search$/i.test(t.tabRenderer?.title)?t.tabRenderer:null);
 if(view?.content){found=true;walk(view.content,false)}
 }
 return {count,videos:Array.from(videos,([id,title])=>({id,title})),found};
}
async function lookup(params){
 const h=params.get('h'),q=(params.get('q')||'').trim(),a=params.get('address');
 if(a){
 if(a.length>200)throw Error();
 const res=await fetch('https://geocoding.geo.census.gov/geocoder/locations/onelineaddress?benchmark=Public_AR_Current&format=json&address='+encodeURIComponent(a),{signal:AbortSignal.timeout(15000)});
 const hits=(await res.json()).result.addressMatches;
 return hits.length===1?{name:hits[0].matchedAddress,...hits[0].coordinates}:{};
 }
 if(!h||!/^[\w.-]{1,60}$/.test(h)||q.length>160)throw Error();
 const res=await fetch('https://www.youtube.com/@'+h+(q?'/search?query='+encodeURIComponent(q):'/videos'),{headers:{'accept-language':'en-US,en;q=0.9','user-agent':'ChannelTours/1.0 (BostonRental Studio)'},signal:AbortSignal.timeout(15000)});
 if(!res.ok)throw Error();
 return parsePage(await res.text(),q);
}
http.createServer(async(req,res)=>{
 const send=(n,v)=>{res.writeHead(n,{'content-type':'application/json','cache-control':'no-store'});res.end(JSON.stringify(v))};
 if(req.url==='/health')return send(200,{ready:true});
 const origin=req.headers.origin;
 if(!origins.includes(origin)||req.method!=='GET'||!req.url.startsWith('/lookup?')||req.url.length>1000)return send(403,{});
 res.setHeader('access-control-allow-origin',origin);res.setHeader('vary','Origin');
 const ip=(req.headers['x-forwarded-for']||req.socket.remoteAddress).split(',')[0];
 const n=(rates.get(ip)||0)+1;rates.set(ip,n);if(n>100)return send(429,{});
 try{
 const params=new URL(req.url,'http://localhost').searchParams;
 const hit=cache.get(req.url);if(hit&&hit.time>Date.now()-300000)return send(200,hit.value);
 const value=await lookup(params);
 if(cache.size>300)cache.delete(cache.keys().next().value);
 cache.set(req.url,{value,time:Date.now()});send(200,value);
 }catch{send(502,{error:'Unable to read public results'})}
}).listen(Number(process.env.PORT||10000),'0.0.0.0');