package ua.jenchen.saveshelf.data.emulators.di

import ua.jenchen.saveshelf.data.emulators.AndroidEmulatorDetector
import ua.jenchen.saveshelf.data.emulators.AndroidPackageLookup
import ua.jenchen.saveshelf.data.emulators.AssetEmulatorCatalog
import ua.jenchen.saveshelf.data.emulators.EmulatorCatalog
import ua.jenchen.saveshelf.data.emulators.EmulatorDetector
import ua.jenchen.saveshelf.data.emulators.PackageLookup
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class EmulatorsModule {
    @Binds abstract fun catalog(impl: AssetEmulatorCatalog): EmulatorCatalog
    @Binds abstract fun detector(impl: AndroidEmulatorDetector): EmulatorDetector
    @Binds abstract fun packageLookup(impl: AndroidPackageLookup): PackageLookup
}
