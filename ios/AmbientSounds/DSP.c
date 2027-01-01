#include "DSP.h"
#include <math.h>
#include <stdlib.h>
#include <stdatomic.h>
#include <string.h>
/* Coefficients and levels are the existing original Android rail model.
   The C PRNG is independently seeded; this is not a replay or exact waveform. */
static const double DEEP_SOS[5][3][6] = {
        {{1.7849863253573451e-08,3.5699726507146903e-08,1.7849863253573451e-08,1,-1.994741783385021,0.99477767233477798},{1,0,-1,1,-1.9963691503369114,0.99644550292918632},{1,-2,1,1,-1.9983093424128686,0.99832625578641432}},
        {{9.5290520011387506e-08,1.9058104002277501e-07,9.5290520011387506e-08,1,-1.9907290758303831,0.99087874653347263},{1,0,-1,1,-1.9937195731509845,0.99400565370041394},{1,-2,1,1,-1.9967757664181041,0.99685442776481059}},
        {{6.0561544540807039e-07,1.2112308908161408e-06,6.0561544540807039e-07,1,-1.9826165075264268,0.98312620296886433},{1,0,-1,1,-1.98790772869912,0.98888598593956456},{1,-2,1,1,-1.9939089042125899,0.99417670811227254}},
        {{3.9939923564210135e-06,7.987984712842027e-06,3.9939923564210135e-06,1,-1.9665309041607384,0.96843305208364283},{1,0,-1,1,-1.9756954725912352,0.9792894551061373},{1,-2,1,1,-1.9878995420490237,0.98892215679315554}},
        {{3.2860301524439227e-05,6.5720603048878453e-05,3.2860301524439227e-05,1,-1.9295111058810452,0.93660220799206162},{1,0,-1,1,-1.9439109556031973,0.9577877840774992},{1,-2,1,1,-1.9742110178914969,0.97794933717730559}},
    };
static const double DEEP_NORM[5] = {2.9316167457929581,9.7441071370068411,10.284848062065063,2.8854434696908196,0.52446987778482856};
static const double DEEP_SIDE[5] = {0.050000000000000003,0.080000000000000002,0.12,0.16,0.20000000000000001};
static const double SMOOTH_SOS[6][3][6] = {
        {{2.5398554777151242e-08,5.0797109554302483e-08,2.5398554777151242e-08,1,-1.9940883548947732,0.99412679480935784},{1,0,-1,1,-1.99583313078706,0.99592038823406248},{1,-2,1,1,-1.998182126605839,0.99819911044217668}},
        {{1.4205608170642091e-07,2.8411216341284183e-07,1.4205608170642091e-07,1,-1.9894218223718985,0.98958247531875398},{1,0,-1,1,-1.9926710764464717,0.99299913602338197},{1,-2,1,1,-1.9964804546068819,0.99655953719542378}},
        {{1.1886981415371581e-06,2.3773962830743162e-06,1.1886981415371581e-06,1,-1.9782983023610523,0.97888778095420825},{1,0,-1,1,-1.9843319458681894,0.98559052042846185},{1,-2,1,1,-1.9929226693823874,0.99320167763478706}},
        {{8.4126626327520745e-06,1.6825325265504149e-05,8.4126626327520745e-06,1,-1.957290646665556,0.95959391168503116},{1,0,-1,1,-1.9676918824430154,0.97252492141855962},{1,-2,1,1,-1.9856011472548283,0.98672097328937791}},
        {{5.0775659210893521e-05,0.00010155131842178704,5.0775659210893521e-05,1,-1.9184238752924063,0.92682096589813301},{1,0,-1,1,-1.9333947198306711,0.95054407993543444},{1,-2,1,1,-1.9708876075421227,0.97514942945046346}},
        {{0.00041654613907574794,0.00083309227815149588,0.00041654613907574794,1,-1.8240780689136813,0.85408068546346683},{1,0,-1,1,-1.8340795285713269,0.89912385556381047},{1,-2,1,1,-1.9359867592057487,0.95082982444674458}},
    };
static const double SMOOTH_NORM[6] = {5.9708256374323474,9.2706020263008622,5.6867684462065418,4.1788522449589696,2.1778092374495981,0.87447957849780045};
static const double SMOOTH_SIDE[6] = {0.10000000000000001,0.14000000000000001,0.20000000000000001,0.25,0.29999999999999999,0.29999999999999999};
struct AmbientDSP {
    int kind; uint64_t rng; int gaussian_ready; double gaussian_saved;
    const int16_t *pcm; size_t frames, position;
    _Atomic unsigned int gain_bits, bass_bits;
    double gain, bass, low[2], mid[6][3][2], side[6][3][2], env_previous, env_output;
    double bands[6], brown, dc;
    double poles[6], hp, bass_pole, brown_pole, rail_scale;
};
_Static_assert(sizeof(unsigned int)==sizeof(float), "32-bit parameter storage");
static unsigned int bits(float f) { unsigned int u; memcpy(&u,&f,sizeof u); return u; }
static float value(unsigned int u) { float f; memcpy(&f,&u,sizeof f); return f; }
static double pole(double hz) { return 1.0-exp(-6.283185307179586*hz/48000.0); }
static double clamp(double x,double lo,double hi) { return !isfinite(x)?lo:fmin(hi,fmax(lo,x)); }
static double noise(AmbientDSP *s) {
    uint64_t x=s->rng; x^=x>>12; x^=x<<25; x^=x>>27; s->rng=x;
    return (double)((x*UINT64_C(2685821657736338717))>>11)/4503599627370496.0-1.0;
}
static double gaussian(AmbientDSP *s) {
    if(s->gaussian_ready){s->gaussian_ready=0;return s->gaussian_saved;}
    double x,y,w; /* Bounded rejection avoids unbounded real-time callback work. */
    for(int i=0;i<16;i++){x=noise(s);y=noise(s);w=x*x+y*y;if(w>1e-12&&w<1){double k=sqrt(-2*log(w)/w);s->gaussian_saved=y*k;s->gaussian_ready=1;return x*k;}}
    return 0;
}
static double filter(double x,const double a[3][6],double z[3][2]) {
    for(int j=0;j<3;j++){double y=a[j][0]*x+z[j][0];z[j][0]=a[j][1]*x-a[j][4]*y+z[j][1];z[j][1]=a[j][2]*x-a[j][5]*y;x=y;}return x;
}
static void frame(AmbientDSP *s,double out[2]) {
    if(s->kind==0||s->kind==5){size_t i=s->position*2;out[0]=s->pcm[i]/32768.0;out[1]=s->pcm[i+1]/32768.0;if(++s->position==s->frames)s->position=0;return;}
    if(s->kind==1||s->kind==6){int deep=s->kind==1,n=deep?5:6;const double (*sos)[3][6]=deep?DEEP_SOS:SMOOTH_SOS;const double *norm=deep?DEEP_NORM:SMOOTH_NORM,*width=deep?DEEP_SIDE:SMOOTH_SIDE;double l=0,r=0;
        for(int i=0;i<n;i++){double m=norm[i]*filter(gaussian(s),sos[i],s->mid[i]);double w=norm[i]*width[i]*filter(gaussian(s),sos[i],s->side[i]);l+=m+w;r+=m-w;}
        double e=gaussian(s);s->env_output=1.5053238196196858e-5*(e+s->env_previous)+0.9999698935236077*s->env_output;s->env_previous=e;
        double scale=s->rail_scale*(1+0.018*tanh(s->env_output/0.0041183238132823565));out[0]=l*scale;out[1]=r*scale;return;
    }
    double white=noise(s),pink=.10*white;
    for(int i=0;i<6;i++){s->bands[i]+=s->poles[i]*(white-s->bands[i]);pink+=s->bands[i]/2.7;}
    s->brown+=s->brown_pole*(white-s->brown);(void)noise(s);
    double raw=s->kind==2?.35*white:s->kind==3?.45*pink:.52*s->brown*5;
    s->dc+=s->hp*(raw-s->dc);out[0]=out[1]=raw-s->dc;
}
AmbientDSP *ambient_create(int kind,uint64_t seed,const int16_t *pcm,size_t frames) {
    if(kind<0||kind>6)return NULL;
    if(kind==0||kind==5){if(!pcm||frames!=(kind==0?10080000u:11520000u))return NULL;}
    else if(pcm||frames)return NULL;
    AmbientDSP *s=calloc(1,sizeof *s);if(!s)return NULL;s->kind=kind;s->rng=seed?seed:UINT64_C(123456789);s->pcm=pcm;s->frames=frames;
    atomic_init(&s->gain_bits,bits(0));atomic_init(&s->bass_bits,bits(0));if(!atomic_is_lock_free(&s->gain_bits)||!atomic_is_lock_free(&s->bass_bits)){free(s);return NULL;}
    const double hz[]={30,90,270,810,2430,7290};for(int i=0;i<6;i++)s->poles[i]=pole(hz[i]);s->hp=pole(28);s->bass_pole=pole(125);s->brown_pole=pole(42);s->rail_scale=.027*pow(10,(kind==1?-.37:-.8)/20);return s;
}
void ambient_destroy(AmbientDSP *s){free(s);}
void ambient_warm(AmbientDSP *s){if(s&&(s->kind==1||s->kind==6)){double p[2];for(int i=0;i<192000;i++)frame(s,p);}}
void ambient_configure(AmbientDSP *s,float volume,float bass_db){if(s){atomic_store_explicit(&s->gain_bits,bits((float)clamp(volume,0,1)),memory_order_relaxed);atomic_store_explicit(&s->bass_bits,bits((float)(pow(10,clamp(bass_db,0,4)/20)-1)),memory_order_relaxed);}}
void ambient_render(AmbientDSP *s,float *l,float *r,size_t n){if(!s||!l||!r)return;double target=value(atomic_load_explicit(&s->gain_bits,memory_order_relaxed)),bt=value(atomic_load_explicit(&s->bass_bits,memory_order_relaxed));for(size_t i=0;i<n;i++){double p[2];frame(s,p);s->gain+=.00012*(target-s->gain);s->bass+=.0007*(bt-s->bass);for(int c=0;c<2;c++){s->low[c]+=s->bass_pole*(p[c]-s->low[c]);double x=(p[c]+s->bass*s->low[c])*s->gain,a=fabs(x);if(a>.65)a=.65+.22*(a-.65)/(.22+a-.65);float y=isfinite(x)?(float)copysign(a,x):0;if(c==0)l[i]=y;else r[i]=y;}}}
