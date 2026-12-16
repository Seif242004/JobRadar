import{a as p,j as t,f as B}from"./query-CVeF1g_I.js";import{u as $,f as q,L as C}from"./react-BmEJhG-5.js";import{u as H,f as j,b as S,e as b,c as I,q as T,d as w,E as W,B as L}from"./index-B3KjxjzW.js";import{m as F}from"./matching-BVeZ8zos.js";import{B as U,b as Y}from"./BandMark-n10gxHS6.js";import{F as X}from"./FitScore-B2LsUMpn.js";import{E as K}from"./EmptyState-BKu68YqO.js";import{P as Q,a as M}from"./Page-3BYJkUvO.js";import{S as A}from"./Skeleton-Bbo5N5o-.js";import{u as J}from"./useProfile-7EMMm6zs.js";import{R as E,b as R,s as Z,t as ee,D as z,r as te,c as D,S as se,d as G,a as ae}from"./ScopeBackdrop-DuK57eQw.js";const re=`#version 300 es
in vec2 a_position;
void main() {
  gl_Position = vec4(a_position, 0.0, 1.0);
}
`,ie=`#version 300 es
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

  // Base: a flat panel with a barely visible lift in the middle.
  vec3 color = u_background + vec3(0.035) * (1.0 - r) * (1.0 - r);

  float bearing = atan(p.x, p.y);
  if (bearing < 0.0) bearing += TAU;

  // Range rings: one-pixel hairlines.
  float grid = 0.0;
  for (int i = 0; i < 6; i++) {
    if (i >= u_ringCount) break;
    grid = max(grid, 0.85 * (1.0 - smoothstep(0.35 * px, 1.1 * px, abs(r - u_rings[i]))));
  }
  // Bearing spokes every 30 degrees, stronger on the four axes; distance measured across the spoke.
  float step30 = TAU / 12.0;
  float a30 = abs(mod(bearing + 0.5 * step30, step30) - 0.5 * step30) * r;
  float axis = abs(mod(bearing + 0.25 * TAU, 0.25 * TAU) - 0.125 * TAU);
  float onAxis = 1.0 - step(0.01, abs(axis - 0.125 * TAU));
  float spoke = (1.0 - smoothstep(0.3 * px, 1.0 * px, a30)) * mix(0.35, 0.7, onAxis) * step(0.03, r);
  grid = max(grid, spoke);
  // Rim scale: short ticks every 5 degrees, longer every 30.
  float step5 = TAU / 72.0;
  float a5 = abs(mod(bearing + 0.5 * step5, step5) - 0.5 * step5) * r;
  float minor = (1.0 - smoothstep(0.3 * px, 1.0 * px, a5)) * step(0.965, r) * 0.6;
  float major = (1.0 - smoothstep(0.3 * px, 1.0 * px, a30)) * step(0.935, r);
  grid = max(grid, max(minor, major));
  // Rim.
  grid = max(grid, 1.0 - smoothstep(0.0, 1.5 * px, abs(r - (1.0 - 1.5 * px))));
  color = mix(color, u_ring, clamp(grid, 0.0, 1.0));

  // Sweep: how far behind the line this fragment is, then a thin line and a soft afterglow.
  float lag = mod(u_sweep - bearing, TAU);               // 0 at the line, grows behind it
  float trail = exp(-lag * 3.2) * step(lag, 2.2) * u_motion;
  float line = (1.0 - smoothstep(0.4 * px, 1.3 * px, lag * r)) * step(lag, 1.0) * u_motion;
  color += u_sweepColor * (trail * 0.16 + line * 0.6) * smoothstep(0.0, 0.05, r);

  // Centre mark.
  color = mix(color, u_sweepColor, 1.0 - smoothstep(0.008, 0.008 + 1.2 * px, r));

  outColor = vec4(color * disc, disc);
}
`,oe=`#version 300 es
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
  float flare = mix(0.6, 0.45 + 0.55 * exp(-lag * 7.0), u_motion);
  v_color = a_color;
  v_intensity = a_intensity;
  v_flare = flare;
  v_highlight = a_highlight;
  gl_Position = vec4(a_position, 0.0, 1.0);
  // The sprite is larger than the dot to leave room for the glow.
  gl_PointSize = a_size * u_pixelRatio * (2.0 + 0.3 * flare + 1.2 * a_highlight);
}
`,ne=`#version 300 es
precision highp float;

in vec3 v_color;
in float v_intensity;
in float v_flare;
in float v_highlight;

out vec4 outColor;

void main() {
  // Distance from the sprite centre, 0..1 at the sprite edge.
  float d = length(gl_PointCoord - 0.5) * 2.0;
  float dotRadius = 0.42 / (1.0 + 0.45 * v_highlight);
  float core = (1.0 - smoothstep(dotRadius - 0.08, dotRadius, d)) * v_flare;
  float glow = exp(-d * d * 9.0) * 0.5 * v_flare;
  float ring = v_highlight * (1.0 - smoothstep(0.02, 0.06, abs(d - 0.8)));

  float alpha = clamp(core * (0.55 + 0.45 * v_intensity) + glow * v_intensity * 0.5 + ring, 0.0, 1.0);
  vec3 color = mix(v_color, vec3(1.0), core * 0.1 * v_intensity + ring * 0.6);
  outColor = vec4(color * alpha, alpha);   // premultiplied
}
`;let _;function le(){if(_!==void 0)return _;try{if(typeof WebGL2RenderingContext>"u")return _=!1;const s=document.createElement("canvas").getContext("webgl2");_=s!==null,s?.getExtension("WEBGL_lose_context")?.loseContext()}catch{_=!1}return _}function V(r,s,e){const a=r.createShader(s);if(!a)throw new Error("createShader failed");if(r.shaderSource(a,e),r.compileShader(a),!r.getShaderParameter(a,r.COMPILE_STATUS)){const o=r.getShaderInfoLog(a);throw r.deleteShader(a),new Error(`Shader compile failed: ${o??"unknown error"}`)}return a}function O(r,s,e){const a=r.createProgram(),o=V(r,r.VERTEX_SHADER,s),l=V(r,r.FRAGMENT_SHADER,e);if(r.attachShader(a,o),r.attachShader(a,l),r.linkProgram(a),r.deleteShader(o),r.deleteShader(l),!r.getProgramParameter(a,r.LINK_STATUS))throw new Error(`Program link failed: ${r.getProgramInfoLog(a)??"unknown error"}`);return a}const N=9;class ce{constructor(s){this.canvas=s;const e=s.getContext("webgl2",{antialias:!0,premultipliedAlpha:!0,alpha:!0});if(!e)throw new Error("WebGL2 unavailable");this.gl=e,this.scope=O(e,re,ie),this.blipProgram=O(e,oe,ne),this.scopeVao=e.createVertexArray(),e.bindVertexArray(this.scopeVao);const a=e.createBuffer();e.bindBuffer(e.ARRAY_BUFFER,a),e.bufferData(e.ARRAY_BUFFER,new Float32Array([-1,-1,3,-1,-1,3]),e.STATIC_DRAW);const o=e.getAttribLocation(this.scope,"a_position");e.enableVertexAttribArray(o),e.vertexAttribPointer(o,2,e.FLOAT,!1,0,0),this.blipVao=e.createVertexArray(),e.bindVertexArray(this.blipVao),this.blipBuffer=e.createBuffer(),e.bindBuffer(e.ARRAY_BUFFER,this.blipBuffer);const l=N*4,n=(u,f,d)=>{const g=e.getAttribLocation(this.blipProgram,u);g<0||(e.enableVertexAttribArray(g),e.vertexAttribPointer(g,f,e.FLOAT,!1,l,d*4))};n("a_position",2,0),n("a_size",1,2),n("a_color",3,3),n("a_intensity",1,6),n("a_bearing",1,7),n("a_highlight",1,8),e.bindVertexArray(null);const m=(u,f)=>Object.fromEntries(f.map(d=>[d,e.getUniformLocation(u,d)]));this.scopeUniforms=m(this.scope,["u_resolution","u_sweep","u_motion","u_rings","u_ringCount","u_background","u_ring","u_sweepColor"]),this.blipUniforms=m(this.blipProgram,["u_pixelRatio","u_sweep","u_motion"]),e.enable(e.BLEND),e.blendFunc(e.ONE,e.ONE_MINUS_SRC_ALPHA)}canvas;gl;scope;blipProgram;scopeVao;blipVao;blipBuffer;scopeUniforms;blipUniforms;blipCount=0;rings=[];frame=0;motion=!0;pixelRatio=1;disposed=!1;setBlips(s,e){const a=new Float32Array(s.length*N);s.forEach((l,n)=>{const m=n*N,[u,f,d]=E[l.band];a.set([l.x,l.y,l.size,u,f,d,l.intensity,l.bearing,l.id===e?1:0],m)});const o=this.gl;o.bindBuffer(o.ARRAY_BUFFER,this.blipBuffer),o.bufferData(o.ARRAY_BUFFER,a,o.DYNAMIC_DRAW),this.blipCount=s.length,this.motion||this.draw(0)}setRings(s){this.rings=s.slice(0,6),this.motion||this.draw(0)}resize(s,e){this.pixelRatio=e;const a=Math.max(1,Math.round(s*e));(this.canvas.width!==a||this.canvas.height!==a)&&(this.canvas.width=a,this.canvas.height=a),this.motion||this.draw(0)}start(s){if(this.motion=s,cancelAnimationFrame(this.frame),!s){this.draw(0);return}const e=a=>{this.disposed||(this.draw(Z(a)),this.frame=requestAnimationFrame(e))};this.frame=requestAnimationFrame(e)}draw(s){const e=this.gl;if(e.isContextLost())return;const{width:a,height:o}=this.canvas;e.viewport(0,0,a,o),e.clearColor(0,0,0,0),e.clear(e.COLOR_BUFFER_BIT);const l=this.motion?1:0;e.useProgram(this.scope);const n=this.scopeUniforms;e.uniform2f(n.u_resolution??null,a,o),e.uniform1f(n.u_sweep??null,s),e.uniform1f(n.u_motion??null,l);const m=new Float32Array(6);if(m.set(this.rings),e.uniform1fv(n.u_rings??null,m),e.uniform1i(n.u_ringCount??null,this.rings.length),e.uniform3fv(n.u_background??null,R.background),e.uniform3fv(n.u_ring??null,R.ring),e.uniform3fv(n.u_sweepColor??null,R.sweep),e.bindVertexArray(this.scopeVao),e.drawArrays(e.TRIANGLES,0,3),this.blipCount>0){e.useProgram(this.blipProgram);const u=this.blipUniforms;e.uniform1f(u.u_pixelRatio??null,this.pixelRatio),e.uniform1f(u.u_sweep??null,s),e.uniform1f(u.u_motion??null,l),e.bindVertexArray(this.blipVao),e.drawArrays(e.POINTS,0,this.blipCount)}e.bindVertexArray(null)}dispose(){this.disposed=!0,cancelAnimationFrame(this.frame);const s=this.gl;s.deleteProgram(this.scope),s.deleteProgram(this.blipProgram),s.deleteBuffer(this.blipBuffer),s.deleteVertexArray(this.scopeVao),s.deleteVertexArray(this.blipVao)}}function de({matches:r,maxAgeMinutes:s=z,trackIds:e,onOpen:a,forceFallback:o,className:l}){const n=H(),[m,u]=p.useState(!1),f=!o&&!m&&le(),[d,g]=p.useState(null),v=p.useMemo(()=>ee(r,{maxAgeMinutes:s,trackIds:e}),[r,s,e]),i=p.useMemo(()=>te(s),[s]),h=v.find(c=>c.id===d)??null,y=p.useMemo(()=>[...v].reverse(),[v]);return t.jsx("div",{className:I("relative",l),children:t.jsxs("div",{role:"group","aria-label":j(b.radar.canvasLabel,{n:v.length}),className:"relative aspect-square w-full rounded-full",onMouseLeave:()=>{g(null)},children:[f?t.jsx(fe,{blips:v,rings:i.map(c=>c.radius),highlightId:d,motion:!n,onFail:()=>{u(!0)}}):t.jsx(me,{blips:v,rings:i.map(c=>c.radius),highlightId:d,motion:!n}),i.map(c=>t.jsx("span",{"aria-hidden":!0,className:"pointer-events-none absolute text-[11px] leading-none text-[#7d838b] tabular",style:{left:"50%",top:`${(1-c.radius)*50}%`,transform:"translate(5px, 4px)"},children:c.label},c.ageMinutes)),y.map(c=>{const k=D(c.x,c.y);return t.jsx("button",{type:"button","aria-label":j(b.radar.blipLabel,{title:c.match.title,company:c.match.companyName??"",fit:c.match.fitScore===null||c.match.fitScore===void 0?"–":Math.round(c.match.fitScore),age:S(c.match.ageMinutes)}),"data-band":c.band,className:"absolute size-7 -translate-x-1/2 -translate-y-1/2 rounded-full focus-visible:outline-2 focus-visible:outline-offset-0 focus-visible:outline-[#6fd3a4]",style:{left:`${k.left}%`,top:`${k.top}%`},onMouseEnter:()=>{g(c.id)},onFocus:()=>{g(c.id)},onBlur:()=>{g(P=>P===c.id?null:P)},onClick:()=>{a(c.id)}},c.id)}),h&&t.jsx(ue,{blip:h})]})})}function ue({blip:r}){const s=D(r.x,r.y),e=s.left>55,a=s.top<30;return t.jsxs("div",{"aria-hidden":!0,className:"pointer-events-none absolute z-10 w-56 rounded-md border border-line-strong bg-surface p-3 text-sm shadow-[var(--shadow-overlay)]",style:{left:`${s.left}%`,top:`${s.top}%`,transform:`translate(${e?"calc(-100% - 14px)":"14px"}, ${a?"8px":"calc(-100% - 8px)"})`},children:[t.jsx("p",{className:"font-medium text-ink",children:r.match.title}),t.jsx("p",{className:"text-ink-2",children:r.match.companyName}),t.jsxs("p",{className:"mt-1 flex items-center gap-2 text-ink-3 tabular",children:[t.jsx("span",{"aria-hidden":!0,className:"size-2 rounded-full",style:{background:G(E[r.band])}}),b.bands[r.band],r.match.fitScore!==null&&r.match.fitScore!==void 0&&t.jsx("span",{children:j(b.matches.fit,{n:Math.round(r.match.fitScore)})}),t.jsx("span",{children:S(r.match.ageMinutes)})]})]})}function fe({blips:r,rings:s,highlightId:e,motion:a,onFail:o}){const l=p.useRef(null),n=p.useRef(null),m=p.useRef(o);p.useEffect(()=>{m.current=o},[o]);const u=p.useRef({blips:r,rings:s,highlightId:e,motion:a});return p.useEffect(()=>{const f=l.current;if(!f)return;let d;try{d=new ce(f)}catch(h){console.warn("[radar] WebGL2 renderer failed, using SVG",h),m.current();return}n.current=d;const g=u.current;d.setRings(g.rings),d.setBlips(g.blips,g.highlightId),d.start(g.motion);const v=new ResizeObserver(([h])=>{h&&d.resize(h.contentRect.width,Math.min(window.devicePixelRatio||1,2))});v.observe(f);const i=h=>{h.preventDefault(),m.current()};return f.addEventListener("webglcontextlost",i),()=>{v.disconnect(),f.removeEventListener("webglcontextlost",i),d.dispose(),n.current=null}},[]),p.useEffect(()=>{n.current?.setRings(s)},[s]),p.useEffect(()=>{n.current?.setBlips(r,e)},[r,e]),p.useEffect(()=>{n.current?.start(a)},[a]),t.jsx("canvas",{ref:l,"aria-hidden":!0,className:"absolute inset-0 size-full"})}function me({blips:r,rings:s,highlightId:e,motion:a=!1}){return t.jsxs("svg",{viewBox:"-1 -1 2 2","aria-hidden":!0,className:"absolute inset-0 size-full","data-testid":"radar-svg",children:[t.jsx(se,{rings:s,motion:a,idPrefix:"radar"}),r.map(o=>{const l=G(E[o.band]),n=o.size/2*.0042,m=o.id===e;return t.jsxs("g",{transform:`translate(${o.x} ${-o.y})`,"data-blip":o.id,children:[t.jsxs("g",{className:a?"scope-afterglow":void 0,style:a?ae(o.bearing):void 0,children:[t.jsx("circle",{r:n*1.9,fill:l,opacity:o.intensity*.14}),t.jsx("circle",{r:m?n*1.3:n,fill:l,opacity:.5+.5*o.intensity})]}),m&&t.jsx("circle",{r:n*2.4,fill:"none",stroke:"#fff",strokeOpacity:"0.85",strokeWidth:"0.005"})]},o.id)})]})}const x=b.radar;function Re(){const r=$(),[s,e]=q(),a=s.get("track")??void 0,o=J(),l=p.useMemo(()=>o.data?.tracks??[],[o.data]),n=p.useMemo(()=>l.map(i=>i.id),[l]),m=(o.data?.preferences.maxPostingAgeDays??21)*1440||z,u=B({queryKey:T.matches.radar(a),queryFn:({signal:i})=>F.list({trackId:a,limit:100},null,i),refetchInterval:6e4}),f=B({queryKey:T.matches.stats,queryFn:({signal:i})=>F.stats(i),refetchInterval:6e4}),d=p.useMemo(()=>u.data?.items??[],[u.data]),g=p.useMemo(()=>d.filter(i=>i.band==="HOT").sort((i,h)=>h.priority-i.priority).slice(0,6),[d]),v=Math.max(1,...w.map(i=>f.data?.perBand[i]??0));return t.jsxs(Q,{title:x.title,lede:x.lede,wide:!0,children:[l.length>1&&t.jsx("div",{role:"group","aria-label":x.trackFilter,className:"flex flex-wrap gap-2",children:[{id:"",name:x.allTracks},...l].map(i=>{const h=(a??"")===i.id;return t.jsx("button",{type:"button","aria-pressed":h,onClick:()=>{const y=new URLSearchParams(s);i.id?y.set("track",i.id):y.delete("track"),e(y,{replace:!0})},className:I("h-9 rounded-sm border px-3 text-sm",h?"border-accent bg-accent-soft text-ink":"border-line-strong text-ink-2 hover:text-ink"),children:i.name},i.id||"all")})}),t.jsxs("div",{className:"grid gap-8 lg:grid-cols-[minmax(0,1fr)_22rem]",children:[t.jsx("div",{className:"flex flex-col items-center gap-4",children:u.isPending?t.jsx(A,{className:"aspect-square w-full max-w-[640px] rounded-full"}):u.isError?t.jsx(W,{error:u.error,onRetry:()=>{u.refetch()}}):t.jsxs(t.Fragment,{children:[t.jsx(de,{className:"w-full max-w-[640px]",matches:d,maxAgeMinutes:m,trackIds:a?void 0:n,onOpen:i=>{r(`/postings/${i}`)}}),t.jsx("ul",{className:"flex flex-wrap justify-center gap-x-5 gap-y-1","aria-label":"Legend",children:w.map(i=>t.jsx("li",{children:t.jsx(U,{band:i})},i))}),d.length===0&&t.jsx(K,{icon:"radar",title:x.emptyTitle,body:x.emptyBody,action:t.jsx(L,{to:"/settings#preferences",size:"sm",children:x.emptyAction}),className:"w-full"})]})}),t.jsxs("aside",{className:"flex flex-col gap-6",children:[t.jsxs(M,{className:"p-5",children:[t.jsxs("div",{className:"mb-4 flex items-baseline justify-between",children:[t.jsx("h2",{className:"text-lg font-semibold",children:x.byBand}),f.data&&t.jsx("span",{className:"text-sm text-ink-3",children:j(x.newHotToday,{n:f.data.newHotToday})})]}),f.isPending?t.jsx("div",{className:"flex flex-col gap-3",children:w.map(i=>t.jsx(A,{className:"h-6"},i))}):t.jsx("dl",{className:"flex flex-col gap-3",children:w.map(i=>{const h=f.data?.perBand[i]??0;return t.jsxs("div",{className:"grid grid-cols-[6rem_1fr_2.5rem] items-center gap-3",title:b.bandHints[i],children:[t.jsx("dt",{children:t.jsx(C,{to:`/matches?band=${i}`,className:"hover:underline",children:t.jsx(U,{band:i})})}),t.jsx("div",{"aria-hidden":!0,className:"h-1.5 rounded-full bg-raised",children:t.jsx("div",{className:"h-full rounded-full",style:{width:`${h/v*100}%`,background:Y[i]}})}),t.jsx("dd",{className:"text-right font-display text-lg font-semibold tabular",children:h})]},i)})})]}),t.jsxs(M,{className:"flex flex-col",children:[t.jsx("h2",{className:"px-5 pt-5 pb-3 text-lg font-semibold",children:x.hotList}),u.isPending?t.jsxs("div",{className:"flex flex-col gap-3 px-5 pb-5",children:[t.jsx(A,{className:"h-12"}),t.jsx(A,{className:"h-12"})]}):g.length===0?t.jsx("p",{className:"px-5 pb-5 text-ink-2",children:x.hotListEmpty}):t.jsx("ul",{className:"divide-y divide-line border-t border-line",children:g.map(i=>t.jsx("li",{children:t.jsxs(C,{to:`/postings/${i.postingId}`,className:"flex items-center gap-3 px-5 py-3 hover:bg-raised",children:[t.jsx(X,{fit:i.fitScore}),t.jsxs("span",{className:"min-w-0 flex-1",children:[t.jsx("span",{className:"block truncate font-medium text-ink",children:i.title}),t.jsxs("span",{className:"block truncate text-sm text-ink-2",children:[i.companyName," ",t.jsx("span",{className:"text-ink-3",children:S(i.ageMinutes)})]})]})]})},i.postingId))}),t.jsx("div",{className:"border-t border-line p-3",children:t.jsx(L,{to:"/matches?band=HOT",variant:"ghost",size:"sm",className:"w-full",children:x.openMatches})})]})]})]})]})}export{Re as RadarPage};
//# sourceMappingURL=RadarPage-BKsPn-qa.js.map
