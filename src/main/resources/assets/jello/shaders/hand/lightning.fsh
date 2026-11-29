#version 150
uniform sampler2D silhouette;
uniform vec4 params;
in vec2 texCoord;
out vec4 fragColor;

float maskAt(vec2 p){return textureLod(silhouette,p,0.).r;}
float hash(vec2 k){
    vec3 p=fract(k.xyx*vec3(.1031,.1030,.0973));
    p+=dot(p,p.yzx+33.33);
    return fract((p.x+p.y)*p.z);
}
float node(vec2 id,float t){
    float phase=t*(1.3+hash(id+11.))+hash(id)*12.;
    float k=floor(phase), f=smoothstep(0.,1.,fract(phase));
    return mix(hash(id+vec2(k,17)),hash(id+vec2(k+1.,17)),f)*2.-1.;
}
// Linear interpolation on triangles keeps the segments angular while their vertices move smoothly.
float field(vec2 p,float t){
    vec2 i=floor(p),f=fract(p);
    float a=node(i,t),d=node(i+1.,t);
    if(f.x>f.y)return (1.-f.x)*a+(f.x-f.y)*node(i+vec2(1,0),t)+f.y*d;
    return (1.-f.y)*a+(f.y-f.x)*node(i+vec2(0,1),t)+f.x*d;
}
void main(){
    vec2 px=1./vec2(textureSize(silhouette,0));
    float unit=max(.55,params.y)*.5, reach=max(4.,12.*unit);
    vec2 x=vec2(px.x*reach,0), y=vec2(0,px.y*reach);
    vec2 grad=vec2(maskAt(texCoord+x)-maskAt(texCoord-x),maskAt(texCoord+y)-maskAt(texCoord-y));
    if(dot(grad,grad)<.02){fragColor=vec4(0);return;}
    vec2 n=normalize(grad),stepUV=n*px;
    float lo=-reach*1.45,hi=-lo;
    if(maskAt(texCoord+lo*stepUV)>=.5 || maskAt(texCoord+hi*stepUV)<.5){fragColor=vec4(0);return;}
    for(int i=0;i<6;i++){
        float mid=(lo+hi)*.5;
        if(maskAt(texCoord+stepUV*mid)<.5)lo=mid;else hi=mid;
    }
    float dist=-(lo+hi)*.5/unit;
    vec2 anchor=texCoord/(px*unit)-n*dist;
    float t=params.x;
    float offset=4.2*field(anchor/15.,t)+1.4*field(anchor/5.8,t*.81);
    float life=smoothstep(-.64,.36,field(anchor/83.+7.,t*.53));
    float width=.65+.48*life;
    float d=abs(dist-offset);
    float fork=field(anchor/29.+31.,t*.74);
    float branch=abs(dist-offset-8.*max(fork,0.));
    float forkLife=smoothstep(0.,.22,fork)*(1.-smoothstep(.45,.75,fork));
    float core=max(exp2(-d*d/(width*width)),forkLife*exp2(-branch*branch/.65));
    float halo=max(exp2(-d*d*.13),forkLife*exp2(-branch*branch*.20));
    float power=params.z*life*(.8+.2*node(vec2(19.),t*1.8));
    fragColor=vec4(power*(vec3(.96,.96,1.)*core+vec3(.31,.25,.55)*halo*.42*params.w),0.);
}
