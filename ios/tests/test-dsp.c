#include "../AmbientSounds/DSP.h"
#include <assert.h>
#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
int main(void){
    const size_t n=48000;float *l=malloc(n*sizeof(float)),*r=malloc(n*sizeof(float)),*a=malloc(n*sizeof(float)),*b=malloc(n*sizeof(float));assert(l&&r&&a&&b);
    assert(!ambient_create(-1,1,NULL,0));assert(!ambient_create(0,1,NULL,0));assert(!ambient_create(5,1,NULL,0));
    for(int kind=1;kind<=6;kind++){if(kind==5)continue;AmbientDSP *x=ambient_create(kind,17,NULL,0),*y=ambient_create(kind,17,NULL,0);assert(x&&y);ambient_warm(x);ambient_warm(y);ambient_configure(x,1,4);ambient_configure(y,1,4);ambient_render(x,l,r,n);ambient_render(y,a,b,137);ambient_render(y,a+137,b+137,n-137);assert(!memcmp(l,a,n*sizeof(float))&&!memcmp(r,b,n*sizeof(float)));double rms=0;for(size_t i=0;i<n;i++){assert(isfinite(l[i])&&isfinite(r[i])&&fabs(l[i])<=.87&&fabs(r[i])<=.87);rms+=l[i]*l[i];}assert(rms/n>1e-6);ambient_render(x,a,b,n);assert(memcmp(l,a,n*sizeof(float)));printf("Original kind %d continuous bounded, RMS %.6f\n",kind,sqrt(rms/n));ambient_configure(x,0,0);ambient_render(x,a,b,n);assert(fabs(a[n-1])<.008);ambient_destroy(x);ambient_destroy(y);}
    size_t frames=10080000u;int16_t *pcm=calloc(frames*2,sizeof(int16_t));assert(pcm);assert(!ambient_create(0,1,pcm,frames-1));for(size_t i=0;i<frames;i++){pcm[i*2]=1000;pcm[i*2+1]=-1000;}AmbientDSP *x=ambient_create(0,1,pcm,frames);assert(x);ambient_configure(x,1,0);for(size_t i=0;i<frames/n+1;i++)ambient_render(x,l,r,n);assert(l[n-1]>.029&&r[n-1]<-.029);ambient_destroy(x);free(pcm);free(l);free(r);free(a);free(b);puts("Known exact frame-bound stereo recording wrap and negative guards passed");return 0;
}
