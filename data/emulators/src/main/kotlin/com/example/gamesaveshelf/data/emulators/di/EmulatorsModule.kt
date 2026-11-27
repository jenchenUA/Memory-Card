package com.example.gamesaveshelf.data.emulators.di

import com.example.gamesaveshelf.data.emulators.AndroidEmulatorDetector
import com.example.gamesaveshelf.data.emulators.AndroidPackageLookup
import com.example.gamesaveshelf.data.emulators.AssetEmulatorCatalog
import com.example.gamesaveshelf.data.emulators.EmulatorCatalog
import com.example.gamesaveshelf.data.emulators.EmulatorDetector
import com.example.gamesaveshelf.data.emulators.PackageLookup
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
