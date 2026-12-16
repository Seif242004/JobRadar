import{a as m,j as r,f as B}from"./query-BhdPARah.js";import{b as K,f as Q,L as I}from"./react-CQBEUKUA.js";import{a as J,f as S,b as M,e as b,c as H,q as F,d as R,E as Z,g as U}from"./index-BFjKkkBT.js";import{m as O,B as V,b as ee}from"./BandMark-CnEBhvxu.js";import{F as te}from"./FitScore-YJ6ImQ7t.js";import{E as se}from"./EmptyState-BrITnOF3.js";import{P as re,a as $}from"./Page-BeuhlAoz.js";import{S as E}from"./Skeleton-BeEe_-9_.js";import{u as ie}from"./useProfile-BZcMeRLx.js";const D=90,z=.07,ne=.95,N=504*60,P=t=>Math.min(1,Math.max(0,t));function Y(t,s=N){const e=Math.max(0,t),i=Math.max(1,s),n=P(Math.log1p(e/D)/Math.log1p(i/D));return z+n*(ne-z)}function ae(t){if(t==null||Number.isNaN(t))return .22;const s=P(t/100);return .22+.78*Math.pow(s,1.6)}function oe(t){const s=t==null?0:P(t/100);return 5+9*Math.pow(s,1.3)}function le(t){let s=2166136261;for(let e=0;e<t.length;e++)s^=t.charCodeAt(e),s=Math.imul(s,16777619);return(s>>>0)/4294967296}function ce(t,s){const e=le(t);if(!s||s.count<=1)return e*Math.PI*2;const i=.08+.84*e;return(s.index+i)/s.count*Math.PI*2}function de(t,s){return{x:Math.sin(s)*t,y:Math.cos(s)*t}}function X(t,s){return{left:(t+1)*50,top:(1-s)*50}}function ue(t,s={}){const e=s.maxAgeMinutes??N,i=s.trackIds??[];return t.flatMap(n=>J(n.band)&&n.ageMinutes<=e?[{m:n,band:n.band}]:[]).map(({m:n,band:l})=>{const o=n.trackId?i.indexOf(n.trackId):-1,h=ce(n.postingId,o>=0?{index:o,count:i.length}:void 0),c=Y(n.ageMinutes,e),{x:d,y:u}=de(c,h);return{id:n.postingId,x:d,y:u,radius:c,bearing:h,intensity:ae(n.fitScore),size:oe(n.fitScore),band:l,match:n}}).sort((n,l)=>n.intensity-l.intensity)}const fe=[60,360,1440,10080,30240];function he(t=N){return fe.filter(s=>s<=t).map(s=>({ageMinutes:s,radius:Y(s,t),label:me(s)}))}function me(t){return t<1440?`${Math.round(t/60)} h`:t<10080?`${Math.round(t/1440)} d`:`${Math.round(t/10080)} wk`}const C={HOT:v("#ff6884"),WARM:v("#f2b04c"),BACKLOG:v("#93a9cf"),DEADLINE:v("#b892f4")},w={background:v("#0a1524"),ring:v("#24425f"),sweep:v("#2fc1b4")};function v(t){const s=t.replace("#",""),e=parseInt(s.length===3?s.replace(/./g,i=>i+i):s,16);return[(e>>16&255)/255,(e>>8&255)/255,(e&255)/255]}const j=([t,s,e],i=1)=>`rgb(${Math.round(t*255)} ${Math.round(s*255)} ${Math.round(e*255)} / ${i})`,G=6e3,pe=t=>t%G/G*Math.PI*2;function xe(t){return m.useSyncExternalStore(s=>{const e=window.matchMedia(t);return e.addEventListener("change",s),()=>{e.removeEventListener("change",s)}},()=>window.matchMedia(t).matches,()=>!1)}const ge=()=>xe("(prefers-reduced-motion: reduce)"),_e=`#version 300 es
in vec2 a_position;
void main() {
  gl_Position = vec4(a_position, 0.0, 1.0);
}
`,ve=`#version 300 es
precision highp float;

uniform vec2 u_resolution;   // drawing buffer size in pixels (square)
uniform float u_sweep;       // sweep bearing in radians, clockwise from north
uniform float u_motion;      // 1 = animated sweep, 0 = reduced motion (no trail)
uniform float u_rings[6];    // ring radii in unit-disc space
uniform int u_ringCount;
uniform vec3 u_background;
uniform vec3 u_ring;
uniform vec3 u_sweepColor;

out vec4 outColor;

const float TAU = 6.28318530718;

void main() {
  // Unit-disc coordinates: centre (0,0), rim at 1, +y north.
  vec2 p = (gl_FragCoord.xy - 0.5 * u_resolution) / (0.5 * min(u_resolution.x, u_resolution.y));
  float r = length(p);
  float px = 2.0 / min(u_resolution.x, u_resolution.y);         // one pixel in unit space

  float disc = 1.0 - smoothstep(1.0 - px, 1.0 + px, r);
  if (disc <= 0.0) { outColor = vec4(0.0); return; }

  // Base: a faint radial lift towards the centre, like a lit CRT.
  vec3 color = u_background * (1.0 + 0.35 * (1.0 - r));

  // Age rings.
  float rings = 0.0;
  for (int i = 0; i < 6; i++) {
    if (i >= u_ringCount) break;
    rings = max(rings, 1.0 - smoothstep(0.0, 1.4 * px, abs(r - u_rings[i])));
  }
  // Rim.
  rings = max(rings, 1.0 - smoothstep(0.0, 2.0 * px, abs(r - (1.0 - 1.5 * px))));
  // Crosshair, fading out towards the rim.
  float cross = (1.0 - smoothstep(0.0, px, min(abs(p.x), abs(p.y)))) * (1.0 - r) * 0.7;
  color = mix(color, u_ring, clamp(rings * 0.9 + cross, 0.0, 1.0));

  // Sweep: bearing of this fragment, then how far behind the sweep line it is.
  float bearing = atan(p.x, p.y);
  if (bearing < 0.0) bearing += TAU;
  float lag = mod(u_sweep - bearing, TAU);               // 0 at the line, grows behind it
  float trail = exp(-lag * 4.2) * u_motion;               // phosphor afterglow
  float line = (1.0 - smoothstep(0.0, 1.6 * px, lag * r)) * step(lag, 1.0) * u_motion;
  color += u_sweepColor * (trail * 0.28 + line * 0.75) * smoothstep(0.0, 0.08, r);

  // Centre mark.
  color = mix(color, u_sweepColor, 1.0 - smoothstep(0.012, 0.012 + 1.5 * px, r));

  outColor = vec4(color * disc, disc);
}
`,be=`#version 300 es
in vec2 a_position;     // unit-disc coordinates
in float a_size;        // CSS pixels
in vec3 a_color;
in float a_intensity;   // 0..1 from fit
in float a_bearing;
in float a_highlight;   // 1 for the hovered/focused blip

uniform float u_pixelRatio;
uniform float u_sweep;
uniform float u_motion;

out vec3 v_color;
out float v_intensity;
out float v_flare;
out float v_highlight;

const float TAU = 6.28318530718;

void main() {
  float lag = mod(u_sweep - a_bearing, TAU) / TAU;   // 0 right after the sweep passes
  float flare = mix(0.35, exp(-lag * 9.0), u_motion);
  v_color = a_color;
  v_intensity = a_intensity;
  v_flare = flare;
  v_highlight = a_highlight;
  gl_Position = vec4(a_position, 0.0, 1.0);
  // The sprite is larger than the dot to leave room for the glow.
  gl_PointSize = a_size * u_pixelRatio * (2.6 + 0.6 * flare + 1.2 * a_highlight);
}
`,ye=`#version 300 es
precision highp float;

in vec3 v_color;
in float v_intensity;
in float v_flare;
in float v_highlight;

out vec4 outColor;

void main() {
  // Distance from the sprite centre, 0..1 at the sprite edge.
  float d = length(gl_PointCoord - 0.5) * 2.0;
  float dotRadius = 0.38 / (1.0 + 0.45 * v_highlight);
  float core = 1.0 - smoothstep(dotRadius - 0.06, dotRadius, d);
  float glow = exp(-d * d * 5.0) * (0.25 + 0.75 * v_flare);
  float ring = v_highlight * (1.0 - smoothstep(0.02, 0.06, abs(d - 0.8)));

  float alpha = clamp(core * (0.55 + 0.45 * v_intensity) + glow * v_intensity * 0.9 + ring, 0.0, 1.0);
  vec3 color = mix(v_color, vec3(1.0), core * 0.18 * v_intensity + ring * 0.6);
  outColor = vec4(color * alpha, alpha);   // premultiplied
}
`;let y;function we(){if(y!==void 0)return y;try{if(typeof WebGL2RenderingContext>"u")return y=!1;const s=document.createElement("canvas").getContext("webgl2");y=s!==null,s?.getExtension("WEBGL_lose_context")?.loseContext()}catch{y=!1}return y}function W(t,s,e){const i=t.createShader(s);if(!i)throw new Error("createShader failed");if(t.shaderSource(i,e),t.compileShader(i),!t.getShaderParameter(i,t.COMPILE_STATUS)){const n=t.getShaderInfoLog(i);throw t.deleteShader(i),new Error(`Shader compile failed: ${n??"unknown error"}`)}return i}function q(t,s,e){const i=t.createProgram(),n=W(t,t.VERTEX_SHADER,s),l=W(t,t.FRAGMENT_SHADER,e);if(t.attachShader(i,n),t.attachShader(i,l),t.linkProgram(i),t.deleteShader(n),t.deleteShader(l),!t.getProgramParameter(i,t.LINK_STATUS))throw new Error(`Program link failed: ${t.getProgramInfoLog(i)??"unknown error"}`);return i}const k=9;class Ae{constructor(s){this.canvas=s;const e=s.getContext("webgl2",{antialias:!0,premultipliedAlpha:!0,alpha:!0});if(!e)throw new Error("WebGL2 unavailable");this.gl=e,this.scope=q(e,_e,ve),this.blipProgram=q(e,be,ye),this.scopeVao=e.createVertexArray(),e.bindVertexArray(this.scopeVao);const i=e.createBuffer();e.bindBuffer(e.ARRAY_BUFFER,i),e.bufferData(e.ARRAY_BUFFER,new Float32Array([-1,-1,3,-1,-1,3]),e.STATIC_DRAW);const n=e.getAttribLocation(this.scope,"a_position");e.enableVertexAttribArray(n),e.vertexAttribPointer(n,2,e.FLOAT,!1,0,0),this.blipVao=e.createVertexArray(),e.bindVertexArray(this.blipVao),this.blipBuffer=e.createBuffer(),e.bindBuffer(e.ARRAY_BUFFER,this.blipBuffer);const l=k*4,o=(c,d,u)=>{const x=e.getAttribLocation(this.blipProgram,c);x<0||(e.enableVertexAttribArray(x),e.vertexAttribPointer(x,d,e.FLOAT,!1,l,u*4))};o("a_position",2,0),o("a_size",1,2),o("a_color",3,3),o("a_intensity",1,6),o("a_bearing",1,7),o("a_highlight",1,8),e.bindVertexArray(null);const h=(c,d)=>Object.fromEntries(d.map(u=>[u,e.getUniformLocation(c,u)]));this.scopeUniforms=h(this.scope,["u_resolution","u_sweep","u_motion","u_rings","u_ringCount","u_background","u_ring","u_sweepColor"]),this.blipUniforms=h(this.blipProgram,["u_pixelRatio","u_sweep","u_motion"]),e.enable(e.BLEND),e.blendFunc(e.ONE,e.ONE_MINUS_SRC_ALPHA)}canvas;gl;scope;blipProgram;scopeVao;blipVao;blipBuffer;scopeUniforms;blipUniforms;blipCount=0;rings=[];frame=0;motion=!0;pixelRatio=1;disposed=!1;setBlips(s,e){const i=new Float32Array(s.length*k);s.forEach((l,o)=>{const h=o*k,[c,d,u]=C[l.band];i.set([l.x,l.y,l.size,c,d,u,l.intensity,l.bearing,l.id===e?1:0],h)});const n=this.gl;n.bindBuffer(n.ARRAY_BUFFER,this.blipBuffer),n.bufferData(n.ARRAY_BUFFER,i,n.DYNAMIC_DRAW),this.blipCount=s.length,this.motion||this.draw(0)}setRings(s){this.rings=s.slice(0,6),this.motion||this.draw(0)}resize(s,e){this.pixelRatio=e;const i=Math.max(1,Math.round(s*e));(this.canvas.width!==i||this.canvas.height!==i)&&(this.canvas.width=i,this.canvas.height=i),this.motion||this.draw(0)}start(s){if(this.motion=s,cancelAnimationFrame(this.frame),!s){this.draw(0);return}const e=i=>{this.disposed||(this.draw(pe(i)),this.frame=requestAnimationFrame(e))};this.frame=requestAnimationFrame(e)}draw(s){const e=this.gl;if(e.isContextLost())return;const{width:i,height:n}=this.canvas;e.viewport(0,0,i,n),e.clearColor(0,0,0,0),e.clear(e.COLOR_BUFFER_BIT);const l=this.motion?1:0;e.useProgram(this.scope);const o=this.scopeUniforms;e.uniform2f(o.u_resolution??null,i,n),e.uniform1f(o.u_sweep??null,s),e.uniform1f(o.u_motion??null,l);const h=new Float32Array(6);if(h.set(this.rings),e.uniform1fv(o.u_rings??null,h),e.uniform1i(o.u_ringCount??null,this.rings.length),e.uniform3fv(o.u_background??null,w.background),e.uniform3fv(o.u_ring??null,w.ring),e.uniform3fv(o.u_sweepColor??null,w.sweep),e.bindVertexArray(this.scopeVao),e.drawArrays(e.TRIANGLES,0,3),this.blipCount>0){e.useProgram(this.blipProgram);const c=this.blipUniforms;e.uniform1f(c.u_pixelRatio??null,this.pixelRatio),e.uniform1f(c.u_sweep??null,s),e.uniform1f(c.u_motion??null,l),e.bindVertexArray(this.blipVao),e.drawArrays(e.POINTS,0,this.blipCount)}e.bindVertexArray(null)}dispose(){this.disposed=!0,cancelAnimationFrame(this.frame);const s=this.gl;s.deleteProgram(this.scope),s.deleteProgram(this.blipProgram),s.deleteBuffer(this.blipBuffer),s.deleteVertexArray(this.scopeVao),s.deleteVertexArray(this.blipVao)}}function je({matches:t,maxAgeMinutes:s=N,trackIds:e,onOpen:i,forceFallback:n,className:l}){const o=ge(),[h,c]=m.useState(!1),d=!n&&!h&&we(),[u,x]=m.useState(null),_=m.useMemo(()=>ue(t,{maxAgeMinutes:s,trackIds:e}),[t,s,e]),a=m.useMemo(()=>he(s),[s]),p=_.find(f=>f.id===u)??null,A=m.useMemo(()=>[..._].reverse(),[_]);return r.jsxs("div",{className:H("relative",l),children:[r.jsxs("div",{role:"group","aria-label":S(b.radar.canvasLabel,{n:_.length}),className:"relative aspect-square w-full rounded-full",onMouseLeave:()=>{x(null)},children:[d?r.jsx(Re,{blips:_,rings:a.map(f=>f.radius),highlightId:u,motion:!o,onFail:()=>{c(!0)}}):r.jsx(Ee,{blips:_,rings:a.map(f=>f.radius),highlightId:u}),a.map(f=>r.jsx("span",{"aria-hidden":!0,className:"pointer-events-none absolute text-xs text-[#8aa3bd] tabular",style:{left:"50%",top:`${(1-f.radius)*50}%`,transform:"translate(4px, -100%)"},children:f.label},f.ageMinutes)),A.map(f=>{const L=X(f.x,f.y);return r.jsx("button",{type:"button","aria-label":S(b.radar.blipLabel,{title:f.match.title,company:f.match.companyName??"",fit:f.match.fitScore===null||f.match.fitScore===void 0?"–":Math.round(f.match.fitScore),age:M(f.match.ageMinutes)}),"data-band":f.band,className:"absolute size-7 -translate-x-1/2 -translate-y-1/2 rounded-full focus-visible:outline-2 focus-visible:outline-offset-0 focus-visible:outline-[#8fe3db]",style:{left:`${L.left}%`,top:`${L.top}%`},onMouseEnter:()=>{x(f.id)},onFocus:()=>{x(f.id)},onBlur:()=>{x(T=>T===f.id?null:T)},onClick:()=>{i(f.id)}},f.id)}),p&&r.jsx(Ne,{blip:p})]}),!d&&!n&&r.jsx("p",{className:"mt-2 text-xs text-ink-3",children:b.radar.fallbackNote})]})}function Ne({blip:t}){const s=X(t.x,t.y),e=s.left>55,i=s.top<30;return r.jsxs("div",{"aria-hidden":!0,className:"pointer-events-none absolute z-10 w-56 rounded-md border border-line-strong bg-surface p-3 text-sm shadow-[var(--shadow-overlay)]",style:{left:`${s.left}%`,top:`${s.top}%`,transform:`translate(${e?"calc(-100% - 14px)":"14px"}, ${i?"8px":"calc(-100% - 8px)"})`},children:[r.jsx("p",{className:"font-medium text-ink",children:t.match.title}),r.jsx("p",{className:"text-ink-2",children:t.match.companyName}),r.jsxs("p",{className:"mt-1 flex items-center gap-2 text-ink-3 tabular",children:[r.jsx("span",{"aria-hidden":!0,className:"size-2 rounded-full",style:{background:j(C[t.band])}}),b.bands[t.band],t.match.fitScore!==null&&t.match.fitScore!==void 0&&r.jsx("span",{children:S(b.matches.fit,{n:Math.round(t.match.fitScore)})}),r.jsx("span",{children:M(t.match.ageMinutes)})]})]})}function Re({blips:t,rings:s,highlightId:e,motion:i,onFail:n}){const l=m.useRef(null),o=m.useRef(null),h=m.useRef(n);m.useEffect(()=>{h.current=n},[n]);const c=m.useRef({blips:t,rings:s,highlightId:e,motion:i});return m.useEffect(()=>{const d=l.current;if(!d)return;let u;try{u=new Ae(d)}catch(p){console.warn("[radar] WebGL2 renderer failed, using SVG",p),h.current();return}o.current=u;const x=c.current;u.setRings(x.rings),u.setBlips(x.blips,x.highlightId),u.start(x.motion);const _=new ResizeObserver(([p])=>{p&&u.resize(p.contentRect.width,Math.min(window.devicePixelRatio||1,2))});_.observe(d);const a=p=>{p.preventDefault(),h.current()};return d.addEventListener("webglcontextlost",a),()=>{_.disconnect(),d.removeEventListener("webglcontextlost",a),u.dispose(),o.current=null}},[]),m.useEffect(()=>{o.current?.setRings(s)},[s]),m.useEffect(()=>{o.current?.setBlips(t,e)},[t,e]),m.useEffect(()=>{o.current?.start(i)},[i]),r.jsx("canvas",{ref:l,"aria-hidden":!0,className:"absolute inset-0 size-full"})}function Ee({blips:t,rings:s,highlightId:e}){const i=j(w.background),n=j(w.ring),l=j(w.sweep);return r.jsxs("svg",{viewBox:"-1 -1 2 2","aria-hidden":!0,className:"absolute inset-0 size-full","data-testid":"radar-svg",children:[r.jsx("defs",{children:r.jsxs("radialGradient",{id:"scope-lift",children:[r.jsx("stop",{offset:"0%",stopColor:l,stopOpacity:"0.12"}),r.jsx("stop",{offset:"100%",stopColor:i,stopOpacity:"0"})]})}),r.jsx("circle",{r:"1",fill:i}),r.jsx("circle",{r:"1",fill:"url(#scope-lift)"}),s.map(o=>r.jsx("circle",{r:o,fill:"none",stroke:n,strokeWidth:"0.006"},o)),r.jsx("circle",{r:"0.995",fill:"none",stroke:n,strokeWidth:"0.01"}),r.jsx("line",{x1:"-1",y1:"0",x2:"1",y2:"0",stroke:n,strokeWidth:"0.004",strokeOpacity:"0.6"}),r.jsx("line",{x1:"0",y1:"-1",x2:"0",y2:"1",stroke:n,strokeWidth:"0.004",strokeOpacity:"0.6"}),r.jsx("circle",{r:"0.014",fill:l}),t.map(o=>{const h=j(C[o.band]),c=o.size/2*.0045,d=o.id===e;return r.jsxs("g",{transform:`translate(${o.x} ${-o.y})`,"data-blip":o.id,children:[r.jsx("circle",{r:c*2.6,fill:h,opacity:o.intensity*.22}),r.jsx("circle",{r:d?c*1.4:c,fill:h,opacity:.45+.55*o.intensity}),d&&r.jsx("circle",{r:c*2.4,fill:"none",stroke:"#fff",strokeWidth:"0.005"})]},o.id)})]})}const g=b.radar;function Fe(){const t=K(),[s,e]=Q(),i=s.get("track")??void 0,n=ie(),l=m.useMemo(()=>n.data?.tracks??[],[n.data]),o=m.useMemo(()=>l.map(a=>a.id),[l]),h=(n.data?.preferences.maxPostingAgeDays??21)*1440||N,c=B({queryKey:F.matches.radar(i),queryFn:({signal:a})=>O.list({trackId:i,limit:100},null,a),refetchInterval:6e4}),d=B({queryKey:F.matches.stats,queryFn:({signal:a})=>O.stats(a),refetchInterval:6e4}),u=m.useMemo(()=>c.data?.items??[],[c.data]),x=m.useMemo(()=>u.filter(a=>a.band==="HOT").sort((a,p)=>p.priority-a.priority).slice(0,6),[u]),_=Math.max(1,...R.map(a=>d.data?.perBand[a]??0));return r.jsxs(re,{title:g.title,lede:g.lede,wide:!0,children:[l.length>1&&r.jsx("div",{role:"group","aria-label":g.trackFilter,className:"flex flex-wrap gap-2",children:[{id:"",name:g.allTracks},...l].map(a=>{const p=(i??"")===a.id;return r.jsx("button",{type:"button","aria-pressed":p,onClick:()=>{const A=new URLSearchParams(s);a.id?A.set("track",a.id):A.delete("track"),e(A,{replace:!0})},className:H("h-9 rounded-sm border px-3 text-sm",p?"border-accent bg-accent-soft text-ink":"border-line-strong text-ink-2 hover:text-ink"),children:a.name},a.id||"all")})}),r.jsxs("div",{className:"grid gap-8 lg:grid-cols-[minmax(0,1fr)_22rem]",children:[r.jsx("div",{className:"flex flex-col items-center gap-4",children:c.isPending?r.jsx(E,{className:"aspect-square w-full max-w-[640px] rounded-full"}):c.isError?r.jsx(Z,{error:c.error,onRetry:()=>{c.refetch()}}):r.jsxs(r.Fragment,{children:[r.jsx(je,{className:"w-full max-w-[640px]",matches:u,maxAgeMinutes:h,trackIds:i?void 0:o,onOpen:a=>{t(`/postings/${a}`)}}),r.jsx("ul",{className:"flex flex-wrap justify-center gap-x-5 gap-y-1","aria-label":"Legend",children:R.map(a=>r.jsx("li",{children:r.jsx(V,{band:a})},a))}),u.length===0&&r.jsx(se,{icon:"radar",title:g.emptyTitle,body:g.emptyBody,action:r.jsx(U,{to:"/settings#preferences",size:"sm",children:g.emptyAction}),className:"w-full"})]})}),r.jsxs("aside",{className:"flex flex-col gap-6",children:[r.jsxs($,{className:"p-5",children:[r.jsxs("div",{className:"mb-4 flex items-baseline justify-between",children:[r.jsx("h2",{className:"text-lg font-semibold",children:g.byBand}),d.data&&r.jsx("span",{className:"text-sm text-ink-3",children:S(g.newHotToday,{n:d.data.newHotToday})})]}),d.isPending?r.jsx("div",{className:"flex flex-col gap-3",children:R.map(a=>r.jsx(E,{className:"h-6"},a))}):r.jsx("dl",{className:"flex flex-col gap-3",children:R.map(a=>{const p=d.data?.perBand[a]??0;return r.jsxs("div",{className:"grid grid-cols-[6rem_1fr_2.5rem] items-center gap-3",title:b.bandHints[a],children:[r.jsx("dt",{children:r.jsx(I,{to:`/matches?band=${a}`,className:"hover:underline",children:r.jsx(V,{band:a})})}),r.jsx("div",{"aria-hidden":!0,className:"h-1.5 rounded-full bg-raised",children:r.jsx("div",{className:"h-full rounded-full",style:{width:`${p/_*100}%`,background:ee[a]}})}),r.jsx("dd",{className:"text-right font-display text-lg font-semibold tabular",children:p})]},a)})})]}),r.jsxs($,{className:"flex flex-col",children:[r.jsx("h2",{className:"px-5 pt-5 pb-3 text-lg font-semibold",children:g.hotList}),c.isPending?r.jsxs("div",{className:"flex flex-col gap-3 px-5 pb-5",children:[r.jsx(E,{className:"h-12"}),r.jsx(E,{className:"h-12"})]}):x.length===0?r.jsx("p",{className:"px-5 pb-5 text-ink-2",children:g.hotListEmpty}):r.jsx("ul",{className:"divide-y divide-line border-t border-line",children:x.map(a=>r.jsx("li",{children:r.jsxs(I,{to:`/postings/${a.postingId}`,className:"flex items-center gap-3 px-5 py-3 hover:bg-raised",children:[r.jsx(te,{fit:a.fitScore}),r.jsxs("span",{className:"min-w-0 flex-1",children:[r.jsx("span",{className:"block truncate font-medium text-ink",children:a.title}),r.jsxs("span",{className:"block truncate text-sm text-ink-2",children:[a.companyName," ",r.jsx("span",{className:"text-ink-3",children:M(a.ageMinutes)})]})]})]})},a.postingId))}),r.jsx("div",{className:"border-t border-line p-3",children:r.jsx(U,{to:"/matches?band=HOT",variant:"ghost",size:"sm",className:"w-full",children:g.openMatches})})]})]})]})]})}export{Fe as RadarPage};
//# sourceMappingURL=RadarPage-D-R14-VG.js.map
