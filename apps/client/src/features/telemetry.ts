import { event } from '../api/platform'

// Shared lifecycle rules for H5 and mini-program. Hidden time is never accumulated.
export function visibleStay(articleId:()=>string) {
 let started=0,elapsed=0
 return {
  show(){
   // #ifdef H5
   if(document.hidden)return
   // #endif
   if(!started)started=Date.now()
  },
  hide(){if(started){elapsed+=Date.now()-started;started=0}},
  flush(){this.hide();const durationMs=Math.min(elapsed,3600000);elapsed=0;if(durationMs>=1000)void event('PAGE_STAY',articleId(),{durationMs})}
 }
}

export function visibleExposure(scope:any) {
 let active=false,observer:any=null
 const pending=new Map<string,ReturnType<typeof setTimeout>>(),sent=new Set<string>()
 function cancel(){for(const timer of pending.values())clearTimeout(timer);pending.clear();observer?.disconnect();observer=null}
 return {
  show(){active=true
   // #ifdef H5
   if(document.hidden)active=false
   // #endif
  },
  hide(){active=false;cancel()},
  reset(){sent.clear();cancel()},
  observe(){
   cancel();if(!active)return
   observer=uni.createIntersectionObserver(scope,{observeAll:true,thresholds:[0,0.5,1]})
   observer.relativeToViewport().observe('.exposure-card',(result:any)=>{
    const id=String(result.dataset?.articleId||'');if(!id||sent.has(id))return
    if(result.intersectionRatio<0.5){const t=pending.get(id);if(t)clearTimeout(t);pending.delete(id);return}
    if(pending.has(id))return
    pending.set(id,setTimeout(()=>{pending.delete(id);if(active){sent.add(id);void event('VISIBLE_EXPOSURE',id,{visibleRatio:0.5,durationMs:1000})}},1000))
   })
  }
 }
}
