package cu.donghuahub.app.di

import android.content.Context
import androidx.room.Room
import cu.donghuahub.app.data.AppDatabase
import cu.donghuahub.app.data.DetailDao
import cu.donghuahub.app.data.DownloadDao
import cu.donghuahub.app.data.EpisodeDao
import cu.donghuahub.app.data.FollowDao
import cu.donghuahub.app.data.SerieDao
import cu.donghuahub.app.data.WatchedDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides
    @Singleton
    fun db(@ApplicationContext ctx: Context): AppDatabase =
        Room.databaseBuilder(ctx, AppDatabase::class.java, "donghuahub.db")
            .addMigrations(cu.donghuahub.app.data.MIGRATION_1_2)
            .fallbackToDestructiveMigration()
            .build()

    @Provides fun serieDao(db: AppDatabase): SerieDao = db.serieDao()
    @Provides fun detailDao(db: AppDatabase): DetailDao = db.detailDao()
    @Provides fun episodeDao(db: AppDatabase): EpisodeDao = db.episodeDao()
    @Provides fun downloadDao(db: AppDatabase): DownloadDao = db.downloadDao()
    @Provides fun followDao(db: AppDatabase): FollowDao = db.followDao()
    @Provides fun watchedDao(db: AppDatabase): WatchedDao = db.watchedDao()
}
