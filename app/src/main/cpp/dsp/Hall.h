#pragma once
// Hall: reverb de salão grande e natural. É a rede FDN com a configuração padrão.
#include "dsp/Fdn.h"

namespace bojo {

using HallParams = ReverbParams;

class Hall : public FdnReverb {
public:
    Hall() : FdnReverb(FdnConfig()) {}
};

}  // namespace bojo
