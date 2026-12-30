#pragma once
// Pedal Hall: salão grande e natural. 5 knobs fixos + Size e Low End + Mid no avançado.
#include "pedals/FdnPedal.h"

namespace bojo {

class HallPedal : public FdnPedal {
public:
    enum { Decay, PreDelay, Mix, Tone, Mod, Size, LowEnd, Mid, Count };

    static constexpr ParamInfo kParams[Count] = {
        {"decay", 0.5f, 20.f, 4.f},       // s
        {"predelay", 50.f, 500.f, 60.f},  // ms, o que se ouve (os 50 ms do USB já contam)
        {"mix", 0.f, 1.f, 0.5f},
        {"tone", 0.f, 1.f, 0.5f},
        {"mod", 0.f, 1.f, 0.3f},
        {"size", 0.f, 1.f, 0.6f},
        {"lowend", 0.f, 1.f, 0.5f},
        {"mid", 0.f, 1.f, 0.5f},
    };

    HallPedal() : FdnPedal("hall", kParams, Count, FdnConfig()) {}
};

}  // namespace bojo
