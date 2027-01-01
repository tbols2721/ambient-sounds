#ifndef AMBIENT_DSP_H
#define AMBIENT_DSP_H
#include <stddef.h>
#include <stdint.h>
/* Render state belongs to one source node. Its parameter targets are lock-free
   atomics; stop the engine before releasing the render state or recorded PCM. */
typedef struct AmbientDSP AmbientDSP;
AmbientDSP *ambient_create(int kind, uint64_t seed, const int16_t *pcm, size_t frames);
void ambient_destroy(AmbientDSP *state);
void ambient_warm(AmbientDSP *state);
void ambient_configure(AmbientDSP *state, float volume, float bass_db);
void ambient_render(AmbientDSP *state, float *left, float *right, size_t frames);
#endif
